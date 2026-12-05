package com.theieltsspells.attendance.infrastructure.persistence;
import com.theieltsspells.attendance.domain.AttendanceRules;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.UUID;
public interface AttendanceRulesRepository extends JpaRepository<AttendanceRules, UUID> {}
