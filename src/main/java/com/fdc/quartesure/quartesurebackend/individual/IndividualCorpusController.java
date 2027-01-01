package com.fdc.quartesure.quartesurebackend.individual;

import com.fdc.quartesure.quartesurebackend.dao.UserDao;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.concurrent.CompletableFuture;

@RestController
@RequestMapping("/admin/individual/corpus")
public class IndividualCorpusController {
    private final IndividualCorpusJob job;
    private final UserDao users;

    public IndividualCorpusController(IndividualCorpusJob job, UserDao users) {
        this.job = job;
        this.users = users;
    }

    private boolean admin(Authentication auth) {
        if (auth == null || !auth.isAuthenticated() || auth.getAuthorities().stream()
                .noneMatch(a -> "ROLE_admin".equalsIgnoreCase(a.getAuthority()))) return false;
        // Recheck the account by authenticated identity, never from request parameters.
        var user = users.findByEmail(auth.getName());
        return user != null && "admin".equalsIgnoreCase(user.getRole()) && "true".equalsIgnoreCase(user.getStatus());
    }

    @PostMapping
    public CompletableFuture<ResponseEntity<Void>> start(Authentication auth,
            @RequestParam(name = "limit", defaultValue = "100") int limit) {
        if (!admin(auth)) return CompletableFuture.completedFuture(ResponseEntity.status(403).build());
        if (limit < 1 || limit > IndividualCorpusJob.MAX)
            return CompletableFuture.completedFuture(ResponseEntity.badRequest().build());
        return job.start(limit).thenApply(result -> switch (result) {
            case ACCEPTED -> ResponseEntity.accepted().build();
            case BUSY -> ResponseEntity.status(409).build();
            case UNAVAILABLE -> ResponseEntity.status(503).build();
        });
    }

    @GetMapping
    public ResponseEntity<IndividualCorpusJob.Status> status(Authentication auth) {
        if (!admin(auth)) return ResponseEntity.status(403).build();
        return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore()).body(job.status());
    }

    @ExceptionHandler(org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class)
    ResponseEntity<Void> invalidLimit() {
        return ResponseEntity.badRequest().build();
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Void> unavailable() {
        return ResponseEntity.status(503).build();
    }
}
