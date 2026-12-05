package com.fdc.quartesure.quartesurebackend.serviceImpl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import com.fdc.quartesure.quartesurebackend.POJO.TrackingAlert;
import com.fdc.quartesure.quartesurebackend.POJO.TrackingRaceResult;

import com.fdc.quartesure.quartesurebackend.service.TrackingAlertEvaluationService;
import com.fdc.quartesure.quartesurebackend.wrapper.TrackingAlertEvaluationWrapper;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class TrackingAlertEvaluationServiceImpl
        implements TrackingAlertEvaluationService {

    private static final String SIMPLE_GAGNANT =
            "E_SIMPLE_GAGNANT";

    private static final String SIMPLE_PLACE =
            "E_SIMPLE_PLACE";

    private static final String MULTI =
            "E_MULTI";

    private final ObjectMapper objectMapper;

    @Override
    public TrackingAlertEvaluationWrapper evaluate(
            TrackingAlert alert,
            TrackingRaceResult result
    ) {

        TrackingAlertEvaluationWrapper evaluation =
                new TrackingAlertEvaluationWrapper();

        evaluation.setAlertType(alert.getAlertType());

        if (result == null
                || !"OFFICIAL".equals(result.getResultStatus())
                || result.getReportsJson() == null) {

            return evaluation;
        }

        try {

            JsonNode alertJson =
                    objectMapper.readTree(alert.getAlertJson());

            JsonNode reports =
                    objectMapper.readTree(result.getReportsJson());

            if (reports == null
                    || !reports.isArray()
                    || reports.isEmpty()) {

                return evaluation;
            }

            switch (alert.getAlertType()) {

                case "CANDIDATE":
                case "SURPRISE":

                    evaluateSimplePlace(
                            alert,
                            reports,
                            evaluation
                    );

                    break;

                case "OPEN":

                    evaluateOpen(
                            alertJson,
                            reports,
                            evaluation
                    );

                    break;

                case "DUTCHING":

                    evaluateDutching(
                            alertJson,
                            reports,
                            evaluation
                    );

                    break;

                default:
                    break;
            }

        } catch (Exception e) {

            log.warn(
                    "[TRACKING-EVALUATION] Alerte {} ignorée : {}",
                    alert.getAlertKey(),
                    e.getMessage()
            );

            evaluation.setEvaluated(false);
        }

        return evaluation;
    }

    private void evaluateSimplePlace(
            TrackingAlert alert,
            JsonNode reports,
            TrackingAlertEvaluationWrapper evaluation
    ) {

        Integer horseNumber = alert.getHorseNumber();

        if (horseNumber == null || horseNumber <= 0) {
            return;
        }

        JsonNode bet = findBet(reports, SIMPLE_PLACE);

        if (bet == null) {
            return;
        }

        if (bet.path("rembourse").asBoolean(false)) {

            evaluation.setRefunded(true);
            return;
        }

        BigDecimal dividend =
                findHorseDividend(bet, horseNumber);

        if (dividend == null) {
            return;
        }

        evaluation.setEvaluated(true);

        evaluation.setSuccess(
                dividend.signum() > 0
        );
    }

    private void evaluateOpen(
            JsonNode alertJson,
            JsonNode reports,
            TrackingAlertEvaluationWrapper evaluation
    ) {

        JsonNode picks =
                alertJson.path("potential").path("picks");

        Set<Integer> favorites =
                extractNumbers(picks.path("favorites"));

        Set<Integer> outsiders =
                extractNumbers(picks.path("outsiders"));

        if (favorites.size() != 4
                || outsiders.size() != 4) {

            return;
        }

        Set<Integer> selection = new HashSet<>(favorites);

        selection.addAll(outsiders);

        if (selection.size() != 8) {
            return;
        }

        JsonNode bet = findBet(reports, MULTI);

        if (bet == null) {
            return;
        }

        if (bet.path("rembourse").asBoolean(false)) {

            evaluation.setRefunded(true);
            return;
        }

        JsonNode payableReports = bet.path("rapports");

        if (!payableReports.isArray()) {
            return;
        }

        boolean validReportFound = false;

        for (JsonNode report : payableReports) {

            // Rang 3 : Multi en 6 dans les rapports observés.
            if (report.path("rangCombinaisonPayable")
                    .asInt(-1) != 3) {

                continue;
            }

            Set<Integer> combination =
                    extractNumbers(
                            report.path("combinaison")
                    );

            if (combination.size() != 4) {
                continue;
            }

            BigDecimal dividend = readDividend(report);

            if (dividend == null
                    || dividend.signum() <= 0) {

                continue;
            }

            validReportFound = true;

            if (!selection.containsAll(combination)) {
                continue;
            }

            Set<Integer> favoriteMatches =
                    new HashSet<>(combination);

            favoriteMatches.retainAll(favorites);

            Set<Integer> outsiderMatches =
                    new HashSet<>(combination);

            outsiderMatches.retainAll(outsiders);

            if (favoriteMatches.size() <= 3
                    && outsiderMatches.size() <= 3) {

                evaluation.setEvaluated(true);
                evaluation.setSuccess(true);

                return;
            }
        }

        evaluation.setEvaluated(validReportFound);
        evaluation.setSuccess(false);
    }

    private void evaluateDutching(
            JsonNode alertJson,
            JsonNode reports,
            TrackingAlertEvaluationWrapper evaluation
    ) {

        JsonNode winningLines = alertJson.path("lines");

        JsonNode placeLines = alertJson.path("placeLines");

        if (!winningLines.isArray()
                || winningLines.isEmpty()) {

            return;
        }

        if (!placeLines.isMissingNode()
                && !placeLines.isNull()
                && !placeLines.isArray()) {

            return;
        }

        JsonNode winningBet =
                findBet(reports, SIMPLE_GAGNANT);

        if (winningBet == null) {
            return;
        }

        JsonNode placeBet =
                findBet(reports, SIMPLE_PLACE);

        if (placeLines.isArray()
                && !placeLines.isEmpty()
                && placeBet == null) {

            return;
        }

        BigDecimal totalStake = BigDecimal.ZERO;

        BigDecimal totalPayout = BigDecimal.ZERO;

        boolean hasSettledBet = false;

        for (JsonNode line : winningLines) {

            BigDecimal stake = readStake(line);

            if (stake == null) {
                return;
            }

            BigDecimal payout =
                    calculateLinePayout(line, winningBet);

            if (payout == null) {
                return;
            }

            totalStake = totalStake.add(stake);

            totalPayout = totalPayout.add(payout);

            if (!winningBet.path("rembourse")
                    .asBoolean(false)) {

                hasSettledBet = true;
            }
        }

        if (placeLines.isArray()) {

            for (JsonNode line : placeLines) {

                BigDecimal stake = readStake(line);

                if (stake == null) {
                    return;
                }

                BigDecimal payout =
                        calculateLinePayout(line, placeBet);

                if (payout == null) {
                    return;
                }

                totalStake = totalStake.add(stake);

                totalPayout = totalPayout.add(payout);

                if (!placeBet.path("rembourse")
                        .asBoolean(false)) {

                    hasSettledBet = true;
                }
            }
        }

        BigDecimal profit =
                totalPayout.subtract(totalStake);

        evaluation.setStake(totalStake);

        evaluation.setPayout(totalPayout);

        evaluation.setProfit(profit);

        evaluation.setRefunded(!hasSettledBet);

        evaluation.setEvaluated(hasSettledBet);

        evaluation.setSuccess(
                hasSettledBet && profit.signum() > 0
        );
    }

    private BigDecimal calculateLinePayout(
            JsonNode line,
            JsonNode bet
    ) {

        BigDecimal stake = readStake(line);

        if (stake == null || bet == null) {
            return null;
        }

        JsonNode horse = line.path("numPmu");

        if (!horse.isIntegralNumber()
                || !horse.canConvertToInt()
                || horse.asInt() <= 0) {

            return null;
        }

        if (bet.path("rembourse").asBoolean(false)) {
            return stake;
        }

        BigDecimal dividend =
                findHorseDividend(bet, horse.asInt());

        if (dividend == null) {
            return null;
        }

        return stake.multiply(dividend);
    }

    private BigDecimal readStake(JsonNode line) {

        JsonNode stake = line.path("stake");

        if (!stake.isNumber()) {
            return null;
        }

        BigDecimal value = stake.decimalValue();

        return value.signum() > 0 ? value : null;
    }

    private JsonNode findBet(
            JsonNode reports,
            String betType
    ) {

        for (JsonNode bet : reports) {

            if (betType.equals(
                    bet.path("typePari").asText()
            )) {

                return bet;
            }
        }

        return null;
    }

    private BigDecimal findHorseDividend(
            JsonNode bet,
            int horseNumber
    ) {

        JsonNode reports = bet.path("rapports");

        if (!reports.isArray() || reports.isEmpty()) {
            return null;
        }

        BigDecimal dividend = null;

        for (JsonNode report : reports) {

            Set<Integer> combination =
                    extractNumbers(
                            report.path("combinaison")
                    );

            BigDecimal value = readDividend(report);

            if (combination.size() != 1
                    || value == null
                    || value.signum() <= 0) {

                return null;
            }

            if (combination.contains(horseNumber)) {

                // Ne pas choisir arbitrairement entre
                // plusieurs rapports différents.
                if (dividend != null
                        && dividend.compareTo(value) != 0) {

                    return null;
                }

                dividend = value;
            }
        }

        // Aucun rapport payable pour ce cheval.
        return dividend == null
                ? BigDecimal.ZERO
                : dividend;
    }

    private BigDecimal readDividend(JsonNode report) {

        JsonNode value =
                report.path("dividendePourUnEuro");

        if (!value.isNumber()) {
            return null;
        }

        BigDecimal cents = value.decimalValue();

        if (cents.signum() < 0) {
            return null;
        }

        // Les rapports PMU sont exprimés en centimes.
        return cents.movePointLeft(2);
    }

    private Set<Integer> extractNumbers(JsonNode array) {

        Set<Integer> numbers = new HashSet<>();

        if (!array.isArray()) {
            return numbers;
        }

        for (JsonNode number : array) {

            if (!number.isIntegralNumber()
                    || !number.canConvertToInt()
                    || number.asInt() <= 0) {

                return new HashSet<>();
            }

            if (!numbers.add(number.asInt())) {
                return new HashSet<>();
            }
        }

        return numbers;
    }
}