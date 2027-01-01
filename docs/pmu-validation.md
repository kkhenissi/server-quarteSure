# Validation PMU V2

|Discipline|Lues|Extraites|Rejetées|Doublons retirés|
|---|---:|---:|---:|---:|
|ATTELE|75|75|0|0|
|CROSS|33|33|0|0|
|HAIE|66|66|0|0|
|MONTE|18|18|0|0|
|PLAT|83|83|0|0|
|STEEPLECHASE|77|77|0|0|

**12 historiques, 352 performances extraites sur 352.** Les 46 valeurs numériques et les 1 108 cotes manquantes en V1 sont récupérées. Les 49 autres colonnes gardent les mêmes effectifs. Le fichier `pmu-real-samples.tsv` est un CSV à virgules avec en-tête `id,content`. Le test compare les observations sources aux sorties de `PerformanceExtractor`, puis traite chaque historique complet.

## Comparaison des extractions

|Champ|Source|V1|V2|
|---|---:|---:|---:|
|`esg_last_odd`|277|0|277|
|`esg_last_reference_odd`|277|0|277|
|`handicap_value`|184|166|184|
|`runner_calculated_weight`|274|249|274|
|`sg_last_odd`|273|0|273|
|`sg_last_reference_odd`|281|0|281|
|`weight_from_conditions`|74|71|74|

- **Cotes** — La reconnaissance de `betShortCode` restitue les quatre séries, y compris les quatre références SG à zéro.
- **Poids** — Les 78 poids calculés et 278 poids des conditions absents restent NULL. Le test confirme que Jackson représente 60.0 sous la forme `6E+1` rejetée par le filtre V1. La V2 lit directement la valeur numérique.
- **Cordes, terrains et ferrures** — Les 123 cordes vont de 1 à 16, aucune ne dépasse le nombre de partants. Les 243 libellés de terrain donnent 243 libellés normalisés, dont 16 PSF Standard et 1 PSF Lente. Les 227 mesures renseignées, avec point ou virgule, sont extraites. Les 61 codes de ferrure sont préservés, y compris quatre codes 0. Aucune interprétation des codes.

## Chronos et vitesse

- Parmi 271 chevaux de rang supérieur à 1, 139 ont un chrono individuel, tous différents de `racetime`. Pour les 132 autres, aucun temps individuel ni vitesse individuelle inventés, y compris les 119 avec `racetime` renseigné.
- Les 165 chronos individuels se terminent par 00 centième. Onze chevaux battus affichent un temps inférieur au temps de course de moins d’une seconde. La précision des données PMU pourrait expliquer cette différence. Le contrôle vérifie la provenance du champ, pas la fiabilité du chronométrage PMU.
- 162 vitesses retenues, dont 143 issues de la réduction et 19 du chrono individuel. 187 performances sans vitesse calculable. Les 94 comparaisons entre deux vitesses ne dépassent jamais 5 %. Trois exclusions sont détaillées ci-dessous.

|Course|Constat|
|---|---|
|2021-11-24:SOL:5|Attelé, 2 160 m en 74 s, soit 29,19 m/s. Vérifier si le chrono correspond à une réduction.|
|2025-04-13:BLA:6|Cross, 5 800 m en 180 s, soit 32,22 m/s.|
|2026-05-05:WAR:5|Attelé, 2 925 m parcourus pour 2 960 m officiels. Différence de −35 m signalée malgré deux vitesses cohérentes.|

## Départs, résultats et identifiants

- Sur 93 courses au trot, 79 reculs nuls, 2 de 20 m, 9 de 25 m, 1 de 40 m, 1 suspect à WAR et 1 sans calcul. Toutes disciplines confondues, 46 AUTOSTART, 17 VOLTE, 289 UNKNOWN et aucune contradiction détectée. Les 28 codes A donnent AUTOSTART.
- 151 des 180 écarts renseignés sont convertis. Les 29 autres restent en texte. TÊTE (9), ENCOLURE (8), NEZ (4), COURTE TÊTE (3), COURTE ENCOLURE (3), LOIN (2).
- Sur 321 statuts PLACE, 6 sans rang (2 CROSS, 1 ATTELE, 1 HAIE, 1 PLAT, 1 STEEPLECHASE). Autres statuts — 13 ARRETE, 8 TOMBE, 7 DISQUALIFIE_POUR_ALLURE_IRREGULIERE, 2 DEROBE et 1 TOMBE_JOCKEY.
- 351 identifiants de course pour 352 couples cheval-course. Deux chevaux partagent `2026-05-14:LLA:3` avec mêmes nom de course, hippodrome, discipline et distance. Aucune collision apparente.

## Lecture du test

Le test `PmuRealSamplesTest` génère les compteurs dans `target/pmu-validation.md`. Il échoue si une valeur numérique contrôlée ou une cote reconnue disparaît ou change, et vérifie les sept totaux attendus.

Les taux ci-dessous comptent les valeurs non NULL sur 352 lignes, y compris les booléens faux et le mode UNKNOWN.

## Renseignement des colonnes

|Colonne|Non NULL|Taux|
|---|---:|---:|
|`arrival_status`|352|100,0 %|
|`blinker`|292|83,0 %|
|`cheval_id`|352|100,0 %|
|`course_id`|352|100,0 %|
|`discipline`|352|100,0 %|
|`distance`|352|100,0 %|
|`distance_covered`|286|81,3 %|
|`distance_from_previous`|180|51,1 %|
|`duplicate_conflicts`|0|0,0 %|
|`earnings_total_pool`|352|100,0 %|
|`esg_last_odd`|277|78,7 %|
|`esg_last_reference_odd`|277|78,7 %|
|`full_conditions`|352|100,0 %|
|`gap_lengths`|151|42,9 %|
|`handicap_value`|184|52,3 %|
|`horse_name`|352|100,0 %|
|`individual_speed_mps`|115|32,7 %|
|`mileage_reduction`|144|40,9 %|
|`mileage_seconds`|144|40,9 %|
|`mileage_speed_mps`|144|40,9 %|
|`race_category`|320|90,9 %|
|`race_date`|352|100,0 %|
|`race_name`|352|100,0 %|
|`race_number`|352|100,0 %|
|`race_type`|191|54,3 %|
|`racecourse`|352|100,0 %|
|`racecourse_code`|352|100,0 %|
|`racetime`|332|94,3 %|
|`rail_position`|123|34,9 %|
|`rider_name`|352|100,0 %|
|`runner_calculated_weight`|274|77,8 %|
|`runner_number`|352|100,0 %|
|`runner_rank`|315|89,5 %|
|`runners_count`|352|100,0 %|
|`setback_meters`|91|25,9 %|
|`setback_suspicious`|92|26,1 %|
|`sg_last_odd`|273|77,6 %|
|`sg_last_reference_odd`|281|79,8 %|
|`shoes`|61|17,3 %|
|`speed_conflict`|94|26,7 %|
|`speed_mps`|162|46,0 %|
|`speed_relative_gap`|94|26,7 %|
|`speed_source`|162|46,0 %|
|`starting_code`|28|8,0 %|
|`starting_contradiction`|352|100,0 %|
|`starting_mode`|352|100,0 %|
|`starting_source`|63|17,9 %|
|`time_record`|165|46,9 %|
|`time_seconds`|165|46,9 %|
|`track_label`|243|69,0 %|
|`track_measure`|227|64,5 %|
|`track_normalized`|243|69,0 %|
|`trainer_name`|352|100,0 %|
|`trainer_opinion`|45|12,8 %|
|`turn`|164|46,6 %|
|`weight_from_conditions`|74|21,0 %|
