# Alimentation manuelle des performances individuelles

Les deux routes exigent le JWT habituel dans `Authorization: Bearer <jeton>`, avec l’autorité exacte `ROLE_admin` et un compte actif de rôle `admin`. La comparaison ignore la casse. Ne jamais placer le jeton dans l’URL. Les chemins sont relatifs au contexte du backend.

## Lancer un seul lot

```http
POST /admin/individual/corpus?limit=100
Authorization: Bearer <jeton>
```

Pas de corps. `limit` est un entier de 1 à 500, par défaut 100. Il borne le nombre de chevaux tentés, erreurs comprises.

| HTTP | Signification |
|---|---|
| 202 | Verrou acquis. Le traitement continue en arrière-plan. |
| 400 | Limite invalide. |
| 401 ou 403 | Authentification ou droits insuffisants. |
| 409 | Un lot est déjà actif. Aucun lot en attente. |
| 503 | Service indisponible. Consulter l’état avant de réessayer. |

## Suivre l’avancement

```http
GET /admin/individual/corpus
Authorization: Bearer <jeton>
```

Exemple fictif de réponse 200 après un premier lot.

```json
{
  "corpus": {
    "total": 36127, "synchronizedV2": 99, "remaining": 36028, "errors": 1,
    "performances": 2840, "runningMs": null
  },
  "batch": {
    "state": "COMPLETED_WITH_ERRORS", "updated": 99, "unchanged": 0, "failed": 1,
    "durationMs": 13400, "lastError": "HORSE_SYNC_FAILED"
  }
}
```

- Les compteurs du corpus proviennent de PostgreSQL. `remaining = total - synchronizedV2` inclut les erreurs. `performances` compte toutes les lignes conservées, y compris les courses anciennes.
- `runningMs` mesure la durée du verrou actif, sinon vaut null. `batch` décrit le lot courant ou le dernier lot de cette instance. Après redémarrage, il revient à `IDLE`. `RUNNING_REMOTE` indique un verrou acquis ailleurs, sans compteurs détaillés locaux.
- États locaux supplémentaires — `RUNNING`, `COMPLETED`, `COMPLETED_WITH_ERRORS`, `FAILED`. Les codes d’erreur possibles sont `HORSE_SYNC_FAILED`, `LOCK_UNAVAILABLE` et `BATCH_INTERRUPTED`. Aucun message brut de la base ni identifiant de cheval n’est retourné.
- Le GET effectue des comptages exacts, dont celui des performances. Espacer les consultations.

## Reprise et limites

Chaque POST sélectionne une page bornée d’identifiants. Les chevaux sans succès V2 sont prioritaires, puis les erreurs les plus anciennes. L’ordre est stabilisé par la date de tentative puis l’identifiant. Chaque cheval apparaît au plus une fois par lot et son historique est lu individuellement. Les succès sont validés indépendamment. Une erreur sur un historique est enregistrée par le service de synchronisation. Une indisponibilité empêchant même cet enregistrement peut interrompre le lot.

Attendre la fin du lot puis relancer manuellement tant que des chevaux restent à traiter. Si `remaining == errors`, examiner les échecs avant toute nouvelle tentative. Aucun déclenchement automatique. La reprise utilise les succès V2 enregistrés, sans recalculer l’empreinte des historiques déjà traités. Ce mécanisme d’alimentation initiale ne détecte donc pas une modification ultérieure d’un historique déjà marqué comme réussi en V2.

Un verrou transactionnel PostgreSQL protège les lots de toutes les instances utilisant ces routes. La coordination réserve une connexion pendant le lot et le service utilise une autre connexion par transaction indépendante. Prévoir au moins deux connexions et une marge pour le trafic HTTP. Après interruption, les transactions validées restent acquises. Le prochain POST reprend les chevaux restants.

## Tests du package individual

Depuis la racine du backend, sous PowerShell, exécuter la suite standard avec Maven.

```powershell
mvn "-Dtest=com.fdc.quartesure.quartesurebackend.individual.*Test" test
```

Les tests unitaires, dont `IndividualCorpusTest` avec MockMvc et Mockito, restent actifs sans base de données. JUnit ignore explicitement `PmuRealSamplesTest` si le fichier `src/test/resources/individual/pmu-real-samples.tsv` est absent. Sa présence suffit pour lancer la validation des 12 historiques avec la commande précédente. Pour contrôler uniquement les données réelles depuis un autre emplacement, utiliser un chemin local existant.

```powershell
mvn "-Dtest=PmuRealSamplesTest" "-Dsafeturf.pmu.sample=C:\donnees\pmu-real-samples.tsv" test
```

Pour inclure `IndividualPostgresTest`, préparer la base locale `127.0.0.1:5433/safeturf_test`, les deux tables publiques de la migration `V20270101__create_cheval_performance.sql` et le fichier PMU. Le rôle local `safeturf_test` doit pouvoir créer un schéma. Le test vérifie la destination et travaille sur des copies de structure dans un schéma dédié, supprimé en fin de test.

```powershell
$env:SAFETURF_TEST_PASSWORD = Read-Host "Mot de passe PostgreSQL local" -MaskInput
try {
    mvn "-Dtest=com.fdc.quartesure.quartesurebackend.individual.*Test" "-Dsafeturf.postgres.local=true" test
} finally {
    Remove-Item Env:SAFETURF_TEST_PASSWORD
}
```

Cette commande utilise PowerShell 7. Le mot de passe seul ne déclenche aucune connexion. Sans option explicite, sans mot de passe ou sans échantillon, JUnit ignore le test PostgreSQL. Vérifier le nombre de tests ignorés dans le bilan Maven.
