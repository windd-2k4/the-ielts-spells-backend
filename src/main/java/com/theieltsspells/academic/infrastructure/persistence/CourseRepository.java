package com.theieltsspells.academic.infrastructure.persistence;

import com.theieltsspells.academic.domain.Course;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.time.LocalDate;
import java.util.List;
import com.theieltsspells.shared.persistence.enums.ClassStatus;
import java.util.UUID;

public interface CourseRepository extends JpaRepository<Course, UUID> {
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Course c where c.id=:id")
    Optional<Course> findForEnrollment(@Param("id") UUID id);

    Optional<Course> findByCodeIgnoreCase(String code);

    Page<Course> findByIsActive(Boolean isActive, Pageable pageable);

    @Query("""
            select c from Course c
            where exists (
                select teacher from ClassTeacher teacher
                where teacher.courseId = c.id and teacher.teacherId = :teacherId
            )
            and (:active is null or c.isActive = :active)
            """)
    Page<Course> findAssignedToTeacher(@Param("teacherId") UUID teacherId,
                                       @Param("active") Boolean active,
                                       Pageable pageable);

    Page<Course> findByIsPublicTrueAndIsActiveTrue(Pageable pageable);

    Page<Course> findByStatusAndIsActiveTrue(ClassStatus status, Pageable pageable);

    List<Course> findByStartsOnBetweenAndIsActiveTrueOrderByStartsOnAsc(LocalDate from, LocalDate to);

    boolean existsByCodeIgnoreCase(String code);
}
