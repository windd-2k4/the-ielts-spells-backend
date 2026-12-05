package com.theieltsspells.attendance.infrastructure.persistence;

import com.theieltsspells.attendance.domain.ZoomSyncJob;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.time.OffsetDateTime;
import java.util.*;

public interface ZoomSyncJobRepository extends JpaRepository<ZoomSyncJob,UUID> {
    @Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select j from ZoomSyncJob j where j.id=:id")
    Optional<ZoomSyncJob> lockById(@Param("id") UUID id);
    @Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select j from ZoomSyncJob j where j.meetingUuid=:uuid")
    Optional<ZoomSyncJob> lockByMeetingUuid(@Param("uuid") String uuid);
    @Query(value="select * from zoom_attendance_sync_jobs where source='CLOUD' and status in ('QUEUED','RETRY','PROCESSING') and attempts<5 and next_attempt_at<=:now order by created_at limit 1 for update skip locked",nativeQuery=true)
    Optional<ZoomSyncJob> claimable(@Param("now") OffsetDateTime now);
    List<ZoomSyncJob> findBySessionIdOrderByMeetingStartedAtDesc(UUID sessionId);
    List<ZoomSyncJob> findTop50ByStatusOrderByMeetingStartedAtDesc(String status);
    @Modifying
    @Query("update ZoomSyncJob j set j.status='QUEUED', j.attempts=0, j.nextAttemptAt=:now where j.source='CLOUD' and j.meetingId=:meetingId and j.status='NEEDS_MAPPING'")
    int requeueMapping(@Param("meetingId") String meetingId,@Param("now") OffsetDateTime now);
    Optional<ZoomSyncJob> findByMeetingUuid(String meetingUuid);
    List<ZoomSyncJob> findTop50ByMeetingIdAndSourceAndStatus(String meetingId,String source,String status);
}
