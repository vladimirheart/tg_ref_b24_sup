package com.example.panel.service;

import com.example.panel.support.PostgresqlJdbcTestSupport;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.sql.*;
import java.lang.reflect.*;
import javax.sql.DataSource;
import org.springframework.jdbc.datasource.AbstractDataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.junit.jupiter.api.*;
import static org.assertj.core.api.Assertions.*;

class ClientDirectoryQueryPostgresTest {
    JdbcTemplate jdbc;
    @BeforeEach void schema() {
        jdbc=PostgresqlJdbcTestSupport.freshJdbcTemplate("client_directory377");
        jdbc.execute("CREATE TABLE channels(id bigint PRIMARY KEY,channel_name text,bot_name text)");
        jdbc.execute("CREATE TABLE messages(user_id bigint,ticket_id text,channel_id bigint,username text,client_name text,created_at timestamptz)");
        jdbc.execute("CREATE TABLE tickets(user_id bigint,ticket_id text,channel_id bigint,status text,resolved_at timestamptz)");
        jdbc.execute("CREATE TABLE chat_history(ticket_id text,channel_id bigint,sender text,timestamp timestamptz)");
        jdbc.execute("CREATE TABLE client_statuses(user_id bigint PRIMARY KEY,status text)");
        jdbc.execute("CREATE TABLE client_blacklist(user_id text PRIMARY KEY,is_blacklisted boolean,unblock_requested boolean)");
        jdbc.update("INSERT INTO channels VALUES(7,'Telegram','tst'),(8,'MAX','other')");
    }
    void populate(int count) {
        jdbc.update("INSERT INTO messages SELECT n,'T-'||n,7,'user'||n,'Client '||n,CURRENT_TIMESTAMP+n*INTERVAL '1 second' FROM generate_series(1,?) n",count);
    }
    ClientDirectoryQuery.Result page(String q,int page,int size,String sort,String direction) {
        return ClientDirectoryQuery.load(jdbc,null,null,q,null,page,size,sort,direction);
    }
    @Test void boundedPageClampsAndCountsTheFullFilteredPopulation() {
        populate(47);jdbc.update("INSERT INTO client_blacklist VALUES('1',TRUE,FALSE),('47',TRUE,TRUE)");
        var first=page("",1,20,"id","asc");assertThat(first.rows()).hasSize(20);assertThat(first.total()).isEqualTo(47);assertThat(first.blacklisted()).isEqualTo(2);
        assertThat(first.rows().getFirst().userId()).isEqualTo(1);
        var last=page("",Integer.MAX_VALUE,20,"id","asc");assertThat(last.page()).isEqualTo(3);assertThat(last.rows()).hasSize(7);
        var filtered=ClientDirectoryQuery.load(jdbc,"1",null,"",null,1,20,"id","desc");
        assertThat(filtered.total()).isEqualTo(47);assertThat(filtered.filtered()).isEqualTo(2);assertThat(filtered.rows().getFirst().userId()).isEqualTo(47);
        assertThat(page("missing",100,20,"id","asc").page()).isEqualTo(1);assertThat(page("missing",100,20,"id","asc").rows()).isEmpty();
        assertThat(page("",1,0,"id","asc").rows()).hasSize(20);assertThat(page("",1,10000,"id","asc").size()).isEqualTo(100);
    }
    @Test void searchIsLiteralAndSortCannotChangeSql() {
        populate(30);jdbc.update("UPDATE messages SET client_name='100%_literal' WHERE user_id=29");
        assertThat(page("%_",1,20,"id","asc").rows()).extracting(ClientDirectoryQuery.Row::userId).containsExactly(29L);
        assertThat(page("' OR TRUE --",1,20,"id","asc").rows()).isEmpty();
        assertThat(page("",1,20,"id; DROP TABLE messages","asc").rows()).hasSize(20);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM messages",Integer.class)).isEqualTo(30);
    }
    @Test void workTimeIsBatchedAndOwnedByTheExactChannel() {
        populate(2);
        jdbc.update("INSERT INTO tickets VALUES(1,'T-1',7,'resolved','2026-12-01T10:00:00Z'),(2,'T-1',8,'resolved','2026-12-02T10:00:00Z')");
        jdbc.update("INSERT INTO chat_history VALUES('T-1',7,'operator','2026-12-01T09:00:00Z'),('T-1',8,'operator','2026-11-01T09:00:00Z')");
        assertThat(page("",1,20,"time","desc").rows().getFirst().minutes()).isEqualTo(60);
        assertThat(page("",1,20,"id","asc").rows().getFirst().minutes()).isEqualTo(60);
    }
    @Test void statementCountDoesNotGrowWithClientPopulationAndConnectionsClose() {
        populate(200);var statements=new AtomicInteger();var active=new AtomicInteger();DataSource delegate=jdbc.getDataSource();
        var counted=new AbstractDataSource(){
            @Override public Connection getConnection() throws SQLException { return wrap(delegate.getConnection()); }
            @Override public Connection getConnection(String u,String p) throws SQLException { return wrap(delegate.getConnection(u,p)); }
            Connection wrap(Connection connection) {
                active.incrementAndGet();var closed=new AtomicBoolean();
                return (Connection)Proxy.newProxyInstance(Connection.class.getClassLoader(),new Class<?>[]{Connection.class},(proxy,method,args)->{
                    if(method.getName().equals("prepareStatement"))statements.incrementAndGet();
                    if(method.getName().equals("close")&&closed.compareAndSet(false,true))active.decrementAndGet();
                    try{return method.invoke(connection,args);}catch(InvocationTargetException error){throw error.getCause();}
                });
            }
        };
        var result=ClientDirectoryQuery.load(new JdbcTemplate(counted),null,null,"",null,1,20,"last","desc");
        assertThat(result.rows()).hasSize(20);assertThat(statements.get()).isEqualTo(1);assertThat(active.get()).isZero();
    }
    @Test void tenConcurrentReadersStayBoundedOnTenThousandClients() throws Exception {
        populate(10000);var pool=Executors.newFixedThreadPool(10);List<Long> times=new ArrayList<>();
        try {
            List<Future<Long>> work=new ArrayList<>();
            for(int i=0;i<30;i++){final int number=i;work.add(pool.submit(()->{
                long start=System.nanoTime();var result=page("",1+number%10,20,"last","desc");
                assertThat(result.rows()).hasSize(20);assertThat(result.total()).isEqualTo(10000);return TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start);
            }));}
            for(var item:work)times.add(item.get(45,TimeUnit.SECONDS));
        } finally {pool.shutdownNow();assertThat(pool.awaitTermination(5,TimeUnit.SECONDS)).isTrue();}
        Collections.sort(times);var output=java.nio.file.Path.of("target/audit-377-query-load.json");
        java.nio.file.Files.writeString(output,"{\"clients\":10000,\"concurrency\":10,\"requests\":30,\"p95_ms\":"+times.get(28)+",\"max_ms\":"+times.getLast()+",\"scope\":\"isolated PostgreSQL directory query; not full-panel capacity\"}");
    }
}
