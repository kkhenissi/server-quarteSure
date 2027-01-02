package com.fdc.quartesure.quartesurebackend.individual;

import com.fdc.quartesure.quartesurebackend.handler.ExceptionResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;

import javax.validation.Valid;
import javax.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import static com.fdc.quartesure.quartesurebackend.individual.IndividualPalmaresService.*;

@RestController
@RequestMapping("/api/individual/palmares")
public class IndividualPalmaresController {
    private final IndividualPalmaresService service;

    public IndividualPalmaresController(IndividualPalmaresService service) {
        this.service = service;
    }

    public record Participant(@NotNull @Positive Integer numPmu, String chevalId,
                              @Positive BigDecimal poids, @Positive Integer corde,
                              @PositiveOrZero Integer recul) {}

    public record Request(@NotBlank String courseKey, @NotNull LocalDate raceDate,
                          @NotBlank String discipline, @Positive Integer distance,
                          String hippodrome, String terrain, String startingMode,
                          @NotEmpty List<@NotNull @Valid Participant> participants) {}

    public record Result(int numPmu, String chevalId, List<Bilan> configurations) {}
    public record Response(String courseKey, List<Result> participants) {}

    @PostMapping
    public Response calculate(@Valid @RequestBody Request request) {
        var numbers = new HashSet<Integer>();
        var ids = new HashSet<String>();
        var runners = new ArrayList<Partant>();
        for (var p : request.participants()) {
            if (!numbers.add(p.numPmu())) throw new IllegalArgumentException("Duplicate numPmu");
            if (p.chevalId() == null || p.chevalId().isBlank()) continue;
            if (!ids.add(p.chevalId())) throw new IllegalArgumentException("Duplicate chevalId");
            runners.add(new Partant(p.numPmu(), p.chevalId(), p.poids(), p.corde(), p.recul()));
        }

        // The service returns early on empty input, before validating the discipline.
        if (runners.isEmpty()) Configuration.applicable(PerformanceNormalizer.label(request.discipline()));
        var course = new Course(request.raceDate(), request.discipline(), request.distance(),
                request.hippodrome(), request.terrain(), request.startingMode());
        var byNumber = new HashMap<Integer, List<Bilan>>();
        for (var result : service.calculer(course, runners))
            byNumber.put(result.partant().numeroPmu(), result.bilans());

        var results = request.participants().stream().map(p -> new Result(p.numPmu(),
                p.chevalId() == null || p.chevalId().isBlank() ? null : p.chevalId(),
                byNumber.get(p.numPmu()))).toList();
        return new Response(request.courseKey(), results);
    }

    @ExceptionHandler({IllegalArgumentException.class, HttpMessageNotReadableException.class})
    ResponseEntity<ExceptionResponse> invalid(Exception error) {
        String message = error instanceof HttpMessageNotReadableException
                ? "Invalid request body" : error.getMessage();
        return ResponseEntity.badRequest().body(ExceptionResponse.builder()
                .validationErrors(Set.of(message)).build());
    }
}
