package com.theieltsspells.identity.infrastructure.persistence;

import com.theieltsspells.identity.domain.StudentProfile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface StudentProfileRepository extends JpaRepository<StudentProfile, UUID> {
    @Modifying(flushAutomatically = true)
    @Query(value = """
            insert into public.student_profiles (user_id, student_code)
            values (:userId, :studentCode)
            on conflict (user_id) do nothing
            """, nativeQuery = true)
    void ensureProfile(@Param("userId") UUID userId, @Param("studentCode") String studentCode);

    @Query("select student from StudentProfile student join fetch student.userRef where student.userId = :id")
    Optional<StudentProfile> findByIdWithProfile(@Param("id") UUID id);

    @Query(value = """
            select student from StudentProfile student join fetch student.userRef profile
            where (:active is null or profile.isActive = :active) and (:query = ''
              or lower(profile.fullName) like lower(concat('%', :query, '%'))
              or lower(coalesce(profile.email, '')) like lower(concat('%', :query, '%'))
              or (:phoneQuery <> '' and replace(replace(replace(coalesce(profile.phone, ''), ' ', ''), '.', ''), '-', '') like concat('%', :phoneQuery, '%')))
            """, countQuery = """
            select count(student) from StudentProfile student join student.userRef profile
            where (:active is null or profile.isActive = :active) and (:query = ''
              or lower(profile.fullName) like lower(concat('%', :query, '%'))
              or lower(coalesce(profile.email, '')) like lower(concat('%', :query, '%'))
              or (:phoneQuery <> '' and replace(replace(replace(coalesce(profile.phone, ''), ' ', ''), '.', ''), '-', '') like concat('%', :phoneQuery, '%')))
            """)
    Page<StudentProfile> searchStudents(@Param("query") String query,
                                        @Param("phoneQuery") String phoneQuery,
                                        @Param("active") Boolean active,
                                        Pageable pageable);

    // Read-only directory projection. Aggregate each source separately so grants cannot multiply attempts.
    String DIRECTORY = """
            with student_directory as (
              select sp.user_id,
                     sp.student_code,
                     greatest(v.last_seen_at, presence.last_seen_at,
                       (select max(m.created_at) from public.student_mobile_activities m where m.student_id = sp.user_id),
                       attempts.latest_at, codes.redeemed_at) as last_seen_at,
                     coalesce(attempts.submitted_count, 0) as submitted_count,
                     coalesce(codes.code_status, 'UNUSED') as code_status,
                     p.full_name,
                     p.email,
                     p.phone,
                     p.avatar_path,
                     p.created_at as joined_at_time,
                     sp.current_band,
                     sp.target_band,
                     p.is_active as profile_active,
                     sp.joined_at,
                     case
                       when exists (select 1 from enrollments e where e.student_id = sp.user_id and e.status::text = 'ACTIVE') then 'ACTIVE'
                       when exists (select 1 from enrollments e where e.student_id = sp.user_id and e.status::text = 'PENDING') then 'PENDING'
                       when exists (select 1 from enrollments e where e.student_id = sp.user_id and e.status::text = 'PAUSED') then 'PAUSED'
                       when exists (select 1 from enrollments e where e.student_id = sp.user_id and e.status::text = 'COMPLETED') then 'COMPLETED'
                       when exists (select 1 from enrollments e where e.student_id = sp.user_id and e.status::text = 'WITHDRAWN') then 'WITHDRAWN'
                       else 'NONE'
                     end as lifecycle_status,
                     coalesce((select count(*) from enrollments e where e.student_id = sp.user_id), 0) as enrollment_count,
                     latest.course_id as current_course_id,
                     latest.course_code as current_course_code,
                     latest.course_name as current_course_name
              from student_profiles sp
              join profiles p on p.id = sp.user_id
              left join public.student_portal_visits v on v.student_id = sp.user_id
              left join public.student_presence presence on presence.student_id = sp.user_id
              left join (
                select student_id, count(submitted_at) as submitted_count,
                       max(greatest(started_at, last_saved_at, submitted_at)) as latest_at
                from public.test_attempts group by student_id
              ) attempts on attempts.student_id = sp.user_id
              left join (
                select g.user_id, max(g.redeemed_at) as redeemed_at,
                       case when bool_or(g.revoked_at is null and (c.kind = 'INTERNAL' or c.expires_at > now())) then 'USED'
                            when bool_or(g.revoked_at is null) then 'EXPIRED'
                            else 'REVOKED' end as code_status
                from public.practice_bank_access_grants g
                join public.practice_bank_access_codes c on c.id = g.code_id
                group by g.user_id
              ) codes on codes.user_id = sp.user_id
              left join lateral (
                select e.course_id, c.code as course_code, c.name as course_name
                from enrollments e
                join courses c on c.id = e.course_id
                where e.student_id = sp.user_id
                order by case e.status::text
                           when 'ACTIVE' then 1
                           when 'PENDING' then 2
                           when 'PAUSED' then 3
                           when 'COMPLETED' then 4
                           when 'WITHDRAWN' then 5
                           else 6
                         end,
                         e.enrolled_at desc
                limit 1
              ) latest on true
            )
            """;
    String FILTERS = """
            where (cast(:active as boolean) is null or d.profile_active = :active)
              and (cast(:lifecycle as text) is null or d.lifecycle_status = :lifecycle)
              and (:query = ''
                or lower(d.full_name) like lower(concat('%', :query, '%'))
                or lower(coalesce(d.email, '')) like lower(concat('%', :query, '%'))
                or lower(d.student_code) like lower(concat('%', :query, '%'))
                or (:phoneQuery <> '' and regexp_replace(coalesce(d.phone, ''), '[^0-9+]', '', 'g') like concat('%', :phoneQuery, '%')))
              and (cast(:codeStatus as text) is null or d.code_status = :codeStatus)
              and (cast(:recency as text) is null
                or (:recency = 'ONLINE' and d.profile_active and d.last_seen_at > now() - interval '5 minutes')
                or (:recency = 'WEEK' and d.last_seen_at > now() - interval '168 hours')
                or (:recency = 'INACTIVE' and d.last_seen_at <= now() - interval '168 hours')
                or (:recency = 'UNKNOWN' and d.last_seen_at is null))
            """;

    @Query(value = DIRECTORY + """
            select d.user_id as "id", d.student_code as "studentCode", d.full_name as "fullName",
                   d.email as "email", d.phone as "phone", d.avatar_path as "avatarPath",
                   d.current_band as "currentBand", d.target_band as "targetBand", d.profile_active as "active",
                   d.lifecycle_status as "lifecycleStatus", d.current_course_id as "currentCourseId",
                   d.current_course_code as "currentCourseCode", d.current_course_name as "currentCourseName",
                   d.enrollment_count as "enrollmentCount", d.joined_at as "joinedAt",
                   d.joined_at_time as "joinedAtTime", d.last_seen_at as "lastSeenAt",
                   d.submitted_count as "submittedCount", d.code_status as "codeStatus"
            from student_directory d
            """ + FILTERS + """
            order by
              case when :directorySort = 'ATTEMPTS_ASC' then d.submitted_count end asc,
              case when :directorySort = 'ATTEMPTS_DESC' then d.submitted_count end desc,
              case when :directorySort = 'JOINED_ASC' then d.joined_at_time end asc nulls last,
              case when :directorySort = 'JOINED_DESC' then d.joined_at_time end desc nulls last,
              case when :directorySort = 'NAME_ASC' then lower(d.full_name) end asc nulls last,
              d.user_id
            """, countQuery = DIRECTORY + "select count(*) from student_directory d\n" + FILTERS, nativeQuery = true)
    Page<StudentDirectoryProjection> searchDirectory(@Param("query") String query,
                                                      @Param("phoneQuery") String phoneQuery,
                                                      @Param("active") Boolean active,
                                                      @Param("lifecycle") String lifecycle,
                                                      @Param("recency") String recency,
                                                      @Param("codeStatus") String codeStatus,
                                                      @Param("directorySort") String directorySort,
                                                      Pageable pageable);
}
