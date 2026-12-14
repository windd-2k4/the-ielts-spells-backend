package com.theieltsspells.attendance.application;

import com.theieltsspells.attendance.infrastructure.zoom.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.scheduling.annotation.Scheduled;
import java.util.UUID;

@Component @RequiredArgsConstructor
public class ZoomSyncWorker {
    private final ZoomSyncStore store;
    private final ZoomApiClient zoom;
    private final ZoomProperties props;
    private final ZoomAttendanceSyncService attendance;
    private final java.util.concurrent.atomic.AtomicBoolean running=new java.util.concurrent.atomic.AtomicBoolean();
    @Scheduled(initialDelayString="${app.zoom.poll-millis:20000}",fixedDelayString="${app.zoom.poll-millis:20000}")
    public void poll() {
        if(!props.basic() && props.isWorkerEnabled() && props.configured() && running.compareAndSet(false,true))
            Thread.startVirtualThread(() -> { try { runOnce(); } finally { running.set(false); } });
    }
    public void runOnce() {
        if(props.basic() || !props.configured()) return;
        var claim=store.claim(); if(claim.isEmpty()) return;
        var c=claim.get(); UUID session=null;
        try {
            session=store.match(c);
            if(session==null) { store.failure(c,null,"NO_MATCH",false); return; }
            store.complete(c,session,zoom.collect(c.meetingUuid()));
            try { attendance.autoDraftFromWorker(session,c.id()); }
            catch(RuntimeException e) { org.slf4j.LoggerFactory.getLogger(ZoomSyncWorker.class).warn("Zoom data ready but automatic attendance draft needs review: jobId={}",c.id(),e); }
        } catch(ZoomApiClient.Failure f) { store.failure(c,session,f.code,f.retryable); }
        catch(RuntimeException e) { store.failure(c,session,"ZOOM_UNAVAILABLE",true); }
    }
}
