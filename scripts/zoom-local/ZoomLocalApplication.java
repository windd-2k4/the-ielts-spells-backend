package com.theieltsspells.zoomlocal;

import com.theieltsspells.NonFinancialIntegrationApplication;
import com.theieltsspells.attendance.application.ZoomBasicSyncService;
import com.theieltsspells.attendance.application.ZoomSyncWorker;
import org.springframework.boot.SpringApplication;
import org.springframework.jdbc.core.JdbcTemplate;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

/** Opt-in local launcher, outside production sources and excluded from packaged artifacts. */
public final class ZoomLocalApplication {
    public static void main(String[] args) throws Exception {
        Path directory = Path.of(System.getenv("ZOOM_LOCAL_RUNTIME")).toRealPath();
        if (!directory.toString().replace('\\','/').endsWith("/.qa/zoom-local-20261217")) throw new IllegalStateException("Dedicated local runtime required");
        var settings = new Properties();
        try (var input = Files.newInputStream(directory.resolve("backend.properties"))) { settings.load(input); }
        if (!settings.getProperty("spring.datasource.url", "").equals("jdbc:postgresql://127.0.0.1:55446/zoom_local")) throw new IllegalStateException("Dedicated local database required");
        settings.forEach((k,v) -> System.setProperty(k.toString(),v.toString()));
        System.setProperty("spring.config.import", "");
        System.setProperty("server.address", "127.0.0.1");
        System.setProperty("server.port", "8096");
        System.setProperty("app.cors.allowed-origins", "http://127.0.0.1:5186,http://localhost:5186");
        System.setProperty("spring.security.oauth2.resourceserver.jwt.issuer-uri", "http://127.0.0.1:8098/auth/v1");
        System.setProperty("spring.security.oauth2.resourceserver.jwt.jwk-set-uri", "http://127.0.0.1:8098/auth/v1/.well-known/jwks.json");
        System.setProperty("spring.security.oauth2.resourceserver.jwt.jws-algorithms", "RS256");
        System.setProperty("app.dictionary.seed-on-startup", "false");
        System.setProperty("app.speech.warmup-enabled", "false");
        System.setProperty("app.writing-evaluation.enabled", "false");
        System.setProperty("app.supabase.url", "http://127.0.0.1:8098");
        System.setProperty("app.supabase.service-role-key", "");
        System.setProperty("logging.level.org.springframework.security", "INFO");
        System.setProperty("app.zoom.enabled", "false"); // Enabled by the user after saving a real Zoom app.
        System.setProperty("app.zoom.mode", "BASIC");
        var context = SpringApplication.run(NonFinancialIntegrationApplication.class);
        try {
        var jdbc = context.getBean(JdbcTemplate.class);
        UUID admin = UUID.fromString(settings.getProperty("zoom.local.admin"));
        UUID course = UUID.fromString(settings.getProperty("zoom.local.course"));
        UUID session = UUID.fromString(settings.getProperty("zoom.local.session"));
        jdbc.update("insert into auth.users(id) values(?) on conflict do nothing", admin);
        jdbc.update("insert into profiles(id,full_name,email) values(?,'Zoom Local Admin','zoom-admin@local.test') on conflict(id) do nothing", admin);
        jdbc.update("insert into user_roles(user_id,role) values(?,'ADMIN') on conflict do nothing", admin);
        jdbc.update("insert into courses(id,code,name,capacity,starts_on,skill_pair,total_sessions,status) values(?,'ZOOM-LOCAL-TRIAL','Zoom - Local Trial',10,current_date,'LISTENING_READING',1,'ACTIVE') on conflict(id) do nothing",course);
        OffsetDateTime start = OffsetDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh")).withSecond(0).withNano(0);
        jdbc.update("insert into course_sessions(id,course_id,session_no,title,starts_at,ends_at) values(?,?,1,'Zoom trial - rename before starting',?,?) on conflict(id) do nothing",session,course,start,start.plusMinutes(30));
        String[] names = {"Nguyễn Phương Anh", "Trần Minh An", "Lê Ngọc Mai"};
        for (int i=0;i<names.length;i++) {
            UUID id = UUID.nameUUIDFromBytes(("zoom-local-student-"+i).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            jdbc.update("insert into auth.users(id) values(?) on conflict do nothing",id);
            jdbc.update("insert into profiles(id,full_name,email) values(?,?,?) on conflict(id) do nothing",id,names[i],"zoom-student-"+(i+1)+"@local.test");
            jdbc.update("insert into student_profiles(user_id,student_code) values(?,?) on conflict(user_id) do nothing",id,"ZOOM00"+(i+1));
            jdbc.update("insert into enrollments(course_id,student_id,status) select ?,?,'ACTIVE' where not exists (select 1 from enrollments where course_id=? and student_id=?)",course,id,course,id);
        }
        // Only Zoom workers are enabled. The shared nonfinancial harness keeps every other scheduler off.
        var executor = Executors.newSingleThreadScheduledExecutor();
        executor.scheduleWithFixedDelay(() -> {
            try { context.getBean(ZoomBasicSyncService.class).draftSettled(); context.getBean(ZoomSyncWorker.class).poll(); }
            catch (Exception e) { System.err.println("Zoom local worker needs review: " + e.getClass().getSimpleName()); }
        }, 10, 10, TimeUnit.SECONDS);
        Runtime.getRuntime().addShutdownHook(new Thread(executor::shutdownNow));
        Files.writeString(directory.resolve("backend-ready.json"), "{\"pid\":"+ProcessHandle.current().pid()+",\"backend\":\"http://127.0.0.1:8096\",\"course\":\""+course+"\",\"session\":\""+session+"\"}");
        System.out.println("ZOOM_LOCAL_READY database=zoom_local; production_connections=none; financial_tables=0");
        } catch (Exception error) {
            context.close();
            throw error;
        }
    }
}
