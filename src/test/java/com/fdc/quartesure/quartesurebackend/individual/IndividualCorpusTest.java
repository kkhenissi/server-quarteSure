package com.fdc.quartesure.quartesurebackend.individual;

import com.fdc.quartesure.quartesurebackend.POJO.User;
import com.fdc.quartesure.quartesurebackend.dao.UserDao;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static com.fdc.quartesure.quartesurebackend.individual.IndividualCorpusJob.Start.*;

class IndividualCorpusTest {
    private static final String PATH = "/admin/individual/corpus";
    private final UserDao users = mock(UserDao.class);
    private final IndividualCorpusJob job = mock(IndividualCorpusJob.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new IndividualCorpusController(job, users)).build();
    private final UsernamePasswordAuthenticationToken admin = token("ROLE_admin");

    private UsernamePasswordAuthenticationToken token(String role) {
        return new UsernamePasswordAuthenticationToken("test", null, List.of(new SimpleGrantedAuthority(role)));
    }

    private void account(String role, String status) {
        var user = new User();
        user.setRole(role);
        user.setStatus(status);
        when(users.findByEmail("test")).thenReturn(user);
    }

    private org.springframework.test.web.servlet.ResultActions postAndAwait(
            org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request) throws Exception {
        var result = mvc.perform(request);
        return result.andReturn().getRequest().isAsyncStarted()
                ? mvc.perform(asyncDispatch(result.andReturn())) : result;
    }

    @Test
    void rejectsAnonymousNonAdminDisabledAndRevoked() throws Exception {
        mvc.perform(get(PATH)).andExpect(status().isForbidden());
        postAndAwait(post(PATH)).andExpect(status().isForbidden());
        account("admin", "true");
        postAndAwait(post(PATH).principal(token("ROLE_notadmin"))).andExpect(status().isForbidden());
        mvc.perform(get(PATH).principal(token("ROLE_user"))).andExpect(status().isForbidden());
        account("admin", "false");
        postAndAwait(post(PATH).principal(admin)).andExpect(status().isForbidden());
        account("user", "true");
        mvc.perform(get(PATH).principal(admin)).andExpect(status().isForbidden());
        verifyNoInteractions(job);
    }

    @Test
    void boundsAdmissionAndStatus() throws Exception {
        account("admin", "true");
        for (String invalid : List.of("-1", "0", "501", "abc")) {
            postAndAwait(post(PATH).principal(admin).param("limit", invalid)).andExpect(status().isBadRequest());
        }
        verifyNoInteractions(job);
        when(job.start(100)).thenReturn(CompletableFuture.completedFuture(ACCEPTED));
        when(job.start(500)).thenReturn(CompletableFuture.completedFuture(BUSY));
        postAndAwait(post(PATH).principal(admin)).andExpect(status().isAccepted());
        postAndAwait(post(PATH).principal(admin).param("limit", "500")).andExpect(status().isConflict());
        when(job.status()).thenReturn(new IndividualCorpusJob.Status(
                new ChevalPerformanceSyncService.Progress(10, 4, 6, 1, 200, null),
                new IndividualCorpusJob.Run("IDLE", 0, 0, 0, 0, null)));
        mvc.perform(get(PATH).principal(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.corpus.remaining").value(6))
                .andExpect(jsonPath("$.batch.state").value("IDLE"));
    }

    @Test
    void noQueueOrSensitiveError() throws Exception {
        var service = mock(ChevalPerformanceSyncService.class);
        when(service.withCorpusLock(any())).thenAnswer(call -> {
            call.getArgument(0, Runnable.class).run();
            return true;
        });
        var release = new CountDownLatch(1);
        when(service.nextIds(1)).thenAnswer(call -> {
            release.await(5, TimeUnit.SECONDS);
            throw new IllegalStateException("private data");
        });
        when(service.progress()).thenReturn(new ChevalPerformanceSyncService.Progress(0,0,0,0,0,null));
        var real = new IndividualCorpusJob(service);
        try {
            assertEquals(ACCEPTED, real.start(1).get(2, TimeUnit.SECONDS));
            assertEquals(BUSY, real.start(1).get(2, TimeUnit.SECONDS));
            release.countDown();
            for (int i = 0; i < 100 && real.status().batch().state().equals("RUNNING"); i++) Thread.sleep(10);
            assertEquals("BATCH_INTERRUPTED", real.status().batch().lastError());
        } finally {
            release.countDown();
            real.stop();
        }
    }
}
