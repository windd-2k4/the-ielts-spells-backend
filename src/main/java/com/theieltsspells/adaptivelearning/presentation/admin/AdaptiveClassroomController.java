package com.theieltsspells.adaptivelearning.presentation.admin;

import com.theieltsspells.academic.application.AcademicMembershipService;
import com.theieltsspells.adaptivelearning.application.*;
import com.theieltsspells.adaptivelearning.application.dto.AdaptiveLearnerProfileResponse;
import com.theieltsspells.adaptivelearning.application.dto.AdaptiveStudioDtos.*;
import com.theieltsspells.shared.security.PermissionPolicy;
import com.theieltsspells.shared.web.PageResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController @RequiredArgsConstructor @RequestMapping("/api/v1/admin")
public class AdaptiveClassroomController {
    private static final String READ="@permissionPolicy.has(authentication,'student.profile.read') or @permissionPolicy.hasForCourse(authentication,#courseId,'test.assignment.manage')";
    private final AdaptiveClassroomService classrooms;
    private final PermissionPolicy permissions;
    private final AcademicMembershipService memberships;
    private final AdaptiveLearningApplicationService adaptive;
    private final AdaptiveStudioService studio;
    @GetMapping("/adaptive-learning/classrooms")
    @PreAuthorize("hasAnyAuthority('admin','manager','teacher','admissions')")
    public List<AdaptiveClassroomService.Classroom> courses(Authentication actor,@RequestParam(required=false) UUID learnerId) {
        return classrooms.courses(learnerId).stream().filter(c->permissions.has(actor,"student.profile.read") || permissions.hasForCourse(actor,c.id(),"test.assignment.manage")).toList();
    }
    @GetMapping("/courses/{courseId}/adaptive-learning") @PreAuthorize(READ)
    public AdaptiveClassroomService.Overview overview(@PathVariable UUID courseId) {return classrooms.overview(courseId);}
    @GetMapping("/courses/{courseId}/adaptive-learning/learners") @PreAuthorize(READ)
    public PageResponse<AdaptiveClassroomService.Learner> learners(@PathVariable UUID courseId,@RequestParam(defaultValue="") String q,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {return classrooms.learners(courseId,q,page,size);}
    private void enrolled(UUID course,UUID learner) {if(!memberships.hasActiveEnrollment(course,learner))throw new AccessDeniedException("Học viên không thuộc khóa học đang hoạt động");}
    @GetMapping("/courses/{courseId}/adaptive-learning/learners/{learnerId}") @PreAuthorize(READ)
    public AdaptiveLearnerProfileResponse profile(@PathVariable UUID courseId,@PathVariable UUID learnerId) {enrolled(courseId,learnerId);return adaptive.learnerProfile(learnerId);}
    @PostMapping("/courses/{courseId}/adaptive-learning/learners/{learnerId}/refresh") @PreAuthorize(READ)
    public AdaptiveLearnerProfileResponse refresh(@PathVariable UUID courseId,@PathVariable UUID learnerId) {enrolled(courseId,learnerId);return adaptive.synchronize(learnerId);}
    @GetMapping("/courses/{courseId}/adaptive-learning/learners/{learnerId}/evidence") @PreAuthorize(READ)
    public PageResponse<Evidence> evidence(@PathVariable UUID courseId,@PathVariable UUID learnerId,@RequestParam(required=false) String component,@RequestParam(required=false) Boolean correct,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {enrolled(courseId,learnerId);return studio.evidence(learnerId,component,correct,page,size);}
    @GetMapping("/courses/{courseId}/adaptive-learning/learners/{learnerId}/decisions") @PreAuthorize(READ)
    public PageResponse<Decision> decisions(@PathVariable UUID courseId,@PathVariable UUID learnerId,@RequestParam(required=false) String status,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {enrolled(courseId,learnerId);return studio.decisions(learnerId,status,page,size);}
}
