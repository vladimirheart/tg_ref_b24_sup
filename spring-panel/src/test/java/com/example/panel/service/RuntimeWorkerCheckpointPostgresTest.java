package com.example.panel.service;
import com.example.panel.support.PostgresqlJdbcTestSupport;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
class RuntimeWorkerCheckpointPostgresTest {
    @Test void delayedReplicaCannotRewindButExplicitOperatorResetRemainsAvailable() throws Exception {
        var jdbc=PostgresqlJdbcTestSupport.freshJdbcTemplate("checkpoint377");var service=new RuntimeWorkerCheckpointService(jdbc);
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var high=pool.submit(()->service.saveLongCursor("worker",900));var low=pool.submit(()->service.saveLongCursor("worker",2));
            high.get(5,java.util.concurrent.TimeUnit.SECONDS);low.get(5,java.util.concurrent.TimeUnit.SECONDS);
            assertThat(service.readLongCursor("worker")).contains(900L);service.saveLongCursor("worker",3);
            assertThat(service.readLongCursor("worker")).contains(900L);
            service.saveCursor("worker","1");assertThat(service.readLongCursor("worker")).contains(1L);
            service.saveCursor("worker","invalid");service.saveLongCursor("worker",5);assertThat(service.readLongCursor("worker")).contains(5L);
        } finally {pool.shutdownNow();}
    }
}
