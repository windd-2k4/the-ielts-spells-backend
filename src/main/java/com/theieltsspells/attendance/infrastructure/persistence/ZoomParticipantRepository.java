package com.theieltsspells.attendance.infrastructure.persistence;
import com.theieltsspells.attendance.domain.ZoomParticipant;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.UUID;
public interface ZoomParticipantRepository extends JpaRepository<ZoomParticipant, UUID> {}
