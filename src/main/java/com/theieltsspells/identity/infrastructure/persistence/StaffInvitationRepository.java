package com.theieltsspells.identity.infrastructure.persistence;

import com.theieltsspells.identity.domain.*;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.*;

public interface StaffInvitationRepository extends JpaRepository<StaffInvitation, UUID> {
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select invitation from StaffInvitation invitation where invitation.id = :id")
    Optional<StaffInvitation> findByIdForUpdate(@org.springframework.data.repository.query.Param("id") UUID id);
    boolean existsByEmailIgnoreCaseAndStatus(String email, InvitationStatus status);
    Optional<StaffInvitation> findFirstByEmailIgnoreCaseAndStatusOrderByInvitedAtDesc(String email, InvitationStatus status);
    Optional<StaffInvitation> findFirstByStaffProfileIdAndStatusOrderByInvitedAtDesc(UUID staffProfileId,
                                                                                     InvitationStatus status);
    Page<StaffInvitation> findAllByStatus(InvitationStatus status, Pageable pageable);
}
