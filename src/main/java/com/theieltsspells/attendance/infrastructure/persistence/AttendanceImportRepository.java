package com.theieltsspells.attendance.infrastructure.persistence;
import com.theieltsspells.attendance.domain.AttendanceImport;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.UUID;
import java.util.List;
public interface AttendanceImportRepository extends JpaRepository<AttendanceImport, UUID> {
    boolean existsBySessionIdAndFileHash(UUID sessionId, String fileHash);
    List<AttendanceImport> findBySessionIdOrderByImportedAtDesc(UUID sessionId);
}
