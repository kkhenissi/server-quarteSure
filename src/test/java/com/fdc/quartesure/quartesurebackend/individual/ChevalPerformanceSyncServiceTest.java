package com.fdc.quartesure.quartesurebackend.individual;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.util.Optional;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.assertThat;
import static com.fdc.quartesure.quartesurebackend.individual.ChevalPerformanceSyncService.*;

class ChevalPerformanceSyncServiceTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final ChevalPerformanceRepository rows = mock(ChevalPerformanceRepository.class);
    private final ChevalPerformanceSyncRepository states = mock(ChevalPerformanceSyncRepository.class);
    private final PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
    private final ChevalPerformanceSyncService service = new ChevalPerformanceSyncService(
            jdbc, rows, states, new PerformanceExtractor(), manager);
    private final String json = PerformanceExtractorTest.document("");

    private void source(String content) {
        when(manager.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus());
        when(jdbc.queryForObject(anyString(), eq(String.class), eq("x"))).thenReturn(content);
    }

    @Test
    void failureRollsBackBeforeRecordingError() {
        source("{");
        assertThat(service.syncHorse("x")).isEqualTo(Outcome.FAILED);
        var order = inOrder(manager, states);
        order.verify(manager).rollback(any());
        order.verify(states).failure(eq("x"), anyString());
        order.verify(manager).commit(any());
        verify(states, never()).success(any(), any(), any());
        verifyNoInteractions(rows);
    }

    @Test
    void unchanged() {
        source(json);
        var state = mock(ChevalPerformanceSync.class);
        when(state.getNormalizationVersion()).thenReturn("V2");
        when(state.getContentHash()).thenReturn(fingerprint(json));
        when(states.findById("x")).thenReturn(Optional.of(state));
        assertThat(service.syncHorse("x")).isEqualTo(Outcome.UNCHANGED);
        verifyNoInteractions(rows);
    }

    @Test
    void versionOrContentChangeForcesImport() {
        source(json);
        var state = mock(ChevalPerformanceSync.class);
        when(states.findById("x")).thenReturn(Optional.of(state));
        when(state.getContentHash()).thenReturn(fingerprint(json), fingerprint(json), fingerprint("old"));
        when(state.getNormalizationVersion()).thenReturn(null, "V1", "V2");
        assertThat(service.syncHorse("x")).isEqualTo(Outcome.UPDATED);
        assertThat(service.syncHorse("x")).isEqualTo(Outcome.UPDATED);
        assertThat(service.syncHorse("x")).isEqualTo(Outcome.UPDATED);
        verify(states, times(3)).success("x", fingerprint(json), "V2");
    }

    @Test
    void commitsTogether() {
        source(json);
        assertThat(service.syncHorse("x")).isEqualTo(Outcome.UPDATED);
        var order = inOrder(rows, states, manager);
        order.verify(rows).upsert(anyList());
        order.verify(states).success("x", fingerprint(json), "V2");
        order.verify(manager).commit(any());
    }
}
