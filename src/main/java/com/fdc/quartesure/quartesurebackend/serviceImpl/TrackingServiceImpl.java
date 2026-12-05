package com.fdc.quartesure.quartesurebackend.serviceImpl;

import com.fdc.quartesure.quartesurebackend.POJO.TrackingAnalysis;
import com.fdc.quartesure.quartesurebackend.POJO.TrackingAlert;
import com.fdc.quartesure.quartesurebackend.POJO.TrackingRaceResult;

import com.fdc.quartesure.quartesurebackend.dao.TrackingAlertDao;
import com.fdc.quartesure.quartesurebackend.dao.TrackingAnalysisDao;
import com.fdc.quartesure.quartesurebackend.dao.TrackingRaceResultDao;
import com.fdc.quartesure.quartesurebackend.service.TrackingService;
import com.fdc.quartesure.quartesurebackend.wrapper.TrackingAlertWrapper;
import com.fdc.quartesure.quartesurebackend.wrapper.TrackingAnalysisWrapper;
import com.fdc.quartesure.quartesurebackend.wrapper.TrackingPersistenceResponseWrapper;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import javax.persistence.EntityManager;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

import static com.fdc.quartesure.quartesurebackend.service.TrackingConstants.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class TrackingServiceImpl implements TrackingService {

    private final TrackingAnalysisDao trackingAnalysisDao;
    private final TrackingAlertDao trackingAlertDao;
    private final TrackingRaceResultDao trackingRaceResultDao;
    private final EntityManager entityManager;

    @Override
    @Transactional
    public TrackingPersistenceResponseWrapper saveAnalysis(
            TrackingAnalysisWrapper request
    ) {

        validateAnalysis(request);

        // Verrou commun à toutes les analyses de cette course.
        lockCourse(request.getCourseKey());

        Optional<TrackingAnalysis> existing =
                trackingAnalysisDao
                        .findByCourseKeyAndPhaseAndConfigVersion(
                                request.getCourseKey(),
                                request.getPhase(),
                                request.getConfigVersion()
                        );

        if (existing.isPresent()) {

            TrackingAnalysis analysis = existing.get();

            return new TrackingPersistenceResponseWrapper(
                    analysis.getId(),
                    analysis.getCourseKey(),
                    analysis.getPhase(),
                    analysis.getConfigVersion(),
                    false,
                    0,
                    "Analyse déjà enregistrée"
            );
        }

        // Une nouvelle analyse doit être reçue avant le départ.
        if (System.currentTimeMillis() >= request.getDepartMs()) {
            throw badRequest("Course déjà partie");
        }

        TrackingAnalysis analysis = new TrackingAnalysis();

        analysis.setCourseKey(request.getCourseKey());
        analysis.setRaceDate(request.getRaceDate());
        analysis.setHippodrome(request.getHippodrome());
        analysis.setReunion(request.getReunion());
        analysis.setCourse(request.getCourse());
        analysis.setDiscipline(request.getDiscipline());
        analysis.setDistance(request.getDistance());
        analysis.setDepartMs(request.getDepartMs());
        analysis.setPhase(request.getPhase());
        analysis.setConfigVersion(request.getConfigVersion());

        analysis.setAnalysedAt(
                toUtcDateTime(request.getAnalysedAt())
        );

        analysis.setAnalysisJson(
                request.getAnalysis().toString()
        );

        analysis = trackingAnalysisDao.saveAndFlush(analysis);

        int alertsSaved = 0;

        for (TrackingAlertWrapper alert : request.getAlerts()) {

            saveAlert(analysis, alert);

            alertsSaved++;
        }

        createPendingResultIfAbsent(analysis);

        log.info(
                "Tracking enregistré : course={}, phase={}, version={}, alertes={}",
                analysis.getCourseKey(),
                analysis.getPhase(),
                analysis.getConfigVersion(),
                alertsSaved
        );

        return new TrackingPersistenceResponseWrapper(
                analysis.getId(),
                analysis.getCourseKey(),
                analysis.getPhase(),
                analysis.getConfigVersion(),
                true,
                alertsSaved,
                "Analyse enregistrée avec succès"
        );
    }

    private void saveAlert(
            TrackingAnalysis analysis,
            TrackingAlertWrapper request
    ) {

        TrackingAlert alert = new TrackingAlert();

        alert.setAlertKey(
                buildAlertKey(
                        analysis.getCourseKey(),
                        analysis.getConfigVersion(),
                        request
                )
        );

        alert.setAnalysis(analysis);
        alert.setAlertType(request.getAlertType());
        alert.setHorseNumber(request.getHorseNumber());

        alert.setMinutesBeforeStart(
                request.getMinutesBeforeStart()
        );

        alert.setAlertAt(
                toUtcDateTime(request.getAlertAt())
        );

        alert.setAlertJson(
                request.getAlert().toString()
        );

        trackingAlertDao.save(alert);
    }

    private void createPendingResultIfAbsent(
            TrackingAnalysis analysis
    ) {

        if (trackingRaceResultDao.existsById(
                analysis.getCourseKey()
        )) {
            return;
        }

        TrackingRaceResult result = new TrackingRaceResult();

        result.setCourseKey(analysis.getCourseKey());
        result.setRaceDate(analysis.getRaceDate());
        result.setResultStatus(PENDING);

        trackingRaceResultDao.save(result);
    }

    private void lockCourse(String courseKey) {

        entityManager.createNativeQuery(
                        "SELECT 1 FROM pg_advisory_xact_lock(" +
                                "hashtextextended(CAST(:courseKey AS text), 0))"
                )
                .setParameter("courseKey", courseKey)
                .getSingleResult();
    }

    private String buildAlertKey(
            String courseKey,
            String configVersion,
            TrackingAlertWrapper alert
    ) {

        String key = courseKey
                + "#" + configVersion
                + "#" + alert.getAlertType();

        if (alert.getHorseNumber() != null) {
            key += "#" + alert.getHorseNumber();
        }

        return key;
    }

    private void validateAnalysis(
            TrackingAnalysisWrapper request
    ) {

        if (!CONFIG_VERSION.equals(request.getConfigVersion())) {
            throw badRequest("Version de configuration non autorisée");
        }

        if (!PHASE_T15.equals(request.getPhase())
                && !PHASE_T5.equals(request.getPhase())) {
            throw badRequest("Phase inconnue");
        }

        if (!request.getAnalysis().isObject()) {
            throw badRequest("Analyse JSON invalide");
        }

        String expectedCourseKey =
                request.getRaceDate().format(
                        DateTimeFormatter.ofPattern("ddMMyyyy")
                )
                        + "-"
                        + request.getReunion()
                        + request.getCourse();

        if (!expectedCourseKey.equals(request.getCourseKey())) {
            throw badRequest("Identifiant de course incohérent");
        }

        if (!request.getRaceDate().equals(
                Instant.ofEpochMilli(request.getDepartMs())
                        .atZone(ZoneId.of("Europe/Paris"))
                        .toLocalDate()
        )) {
            throw badRequest("Date de course incohérente");
        }

        if (!request.getCourseKey().equals(
                request.getAnalysis().path("courseKey").asText()
        )) {
            throw badRequest("Identifiant JSON incohérent");
        }

        long analysedAt = request.getAnalysedAt();
        long departMs = request.getDepartMs();

        if (analysedAt >= departMs) {
            throw badRequest("Analyse réalisée après le départ");
        }

        if (analysedAt > System.currentTimeMillis() + 30_000L) {
            throw badRequest("Date d'analyse future");
        }

        if (request.getAnalysis().path("analysedAt").asLong()
                != analysedAt) {
            throw badRequest("Horodatage JSON incohérent");
        }

        long remainingMs = departMs - analysedAt;

        if (PHASE_T15.equals(request.getPhase())) {

            if (remainingMs > 15 * 60_000L
                    || remainingMs <= 5 * 60_000L) {

                throw badRequest("Analyse hors fenêtre T15");
            }

        } else {

            if (remainingMs > 5 * 60_000L) {
                throw badRequest("Analyse hors fenêtre T5");
            }
        }

        Set<String> alertKeys = new HashSet<>();

        for (TrackingAlertWrapper alert : request.getAlerts()) {

            validateAlert(request, alert);

            String alertKey = buildAlertKey(
                    request.getCourseKey(),
                    request.getConfigVersion(),
                    alert
            );

            if (!alertKeys.add(alertKey)) {
                throw badRequest("Alerte dupliquée dans la requête");
            }
        }
    }

    private void validateAlert(
            TrackingAnalysisWrapper analysis,
            TrackingAlertWrapper alert
    ) {

        String type = alert.getAlertType();

        if (!alert.getAlert().isObject()) {
            throw badRequest("Alerte JSON invalide");
        }

        if (alert.getAlert().path("isTest").asBoolean(false)) {
            throw badRequest("Les alertes de test sont interdites");
        }

        if (alert.getAlertAt() < analysis.getAnalysedAt()
                || alert.getAlertAt() >= analysis.getDepartMs()
                || alert.getAlertAt() > System.currentTimeMillis() + 30_000L) {
            throw badRequest("Date d'alerte invalide");
        }

        if (!analysis.getCourseKey().equals(
                alert.getAlert().path("course").path("key").asText()
        )) {
            throw badRequest("Course de l'alerte incohérente");
        }

        if (PHASE_T15.equals(analysis.getPhase())) {

            if (!CANDIDATE.equals(type)
                    && !SURPRISE.equals(type)
                    && !OPEN.equals(type)) {

                throw badRequest("Type d'alerte interdit en T15");
            }

            if (analysis.getDepartMs() - alert.getAlertAt()
                    <= 5 * 60_000L) {
                throw badRequest("Alerte T15 émise trop tard");
            }

        } else if (!DUTCHING.equals(type)) {

            throw badRequest("Seul le Dutching est autorisé en T5");
        }

        if (CANDIDATE.equals(type) || SURPRISE.equals(type)) {

            if (alert.getHorseNumber() == null
                    || alert.getHorseNumber() <= 0) {

                throw badRequest("Numéro de cheval obligatoire");
            }

            if (alert.getAlert().path("horse").path("numPmu").asInt()
                    != alert.getHorseNumber()) {
                throw badRequest("Numéro de cheval incohérent");
            }

        } else if (alert.getHorseNumber() != null) {

            throw badRequest(
                    "Numéro de cheval interdit pour ce type d'alerte"
            );
        }
    }

    private LocalDateTime toUtcDateTime(Long timestamp) {

        return LocalDateTime.ofInstant(
                Instant.ofEpochMilli(timestamp),
                ZoneOffset.UTC
        );
    }

    private ResponseStatusException badRequest(String message) {

        return new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                message
        );
    }
}