> Bản đối chiếu skip lịch sử Giai đoạn 2b; không phải tổng skip hiện tại. Xem [báo cáo 2b](D:/KLTN/artifacts/mastery-2b/verification.md), [báo cáo 4b](D:/KLTN/artifacts/phase4b/review.md) và [danh sách skip cuối 4b](D:/KLTN/artifacts/phase4b/skipped-tests.json).

# Skip tăng từ 21 lên 40

Baseline: 21. Giai đoạn 2: 40. Tăng: 19.

- `com.theieltsspells.adaptivelearning.application.AdaptiveStudioBrowserQaTests.v2EngineSimulationReplayAndRollbackUseTheSameKernel` — opt-in browser QA, thiếu biến ADAPTIVE_STUDIO_UI_QA=true.
- `com.theieltsspells.adaptivelearning.application.GoalGapBrowserTests.aPublishedMappingWithoutEligibleContentReturnsAnHonestConflict` — opt-in browser QA, thiếu biến GOAL_GAP_BROWSER_QA=true.
- `com.theieltsspells.adaptivelearning.application.GoalGapBrowserTests.completingAnAlreadyCompletedPlacementTwicePreservesStoredResult` — opt-in browser QA, thiếu biến GOAL_GAP_BROWSER_QA=true.
- `com.theieltsspells.adaptivelearning.application.GoalGapBrowserTests.gapUsesOnlyBackendVerifiedSnapshotAndExistingPortalGoal` — opt-in browser QA, thiếu biến GOAL_GAP_BROWSER_QA=true.
- `com.theieltsspells.adaptivelearning.application.GoalGapBrowserTests.gradedEventIsProcessedOnceAndMistakesAreOwnedByTheLearner` — opt-in browser QA, thiếu biến GOAL_GAP_BROWSER_QA=true.
- `com.theieltsspells.adaptivelearning.application.GoalGapBrowserTests.historicalEventPayloadWithoutSourceDefaultsToPractice` — opt-in browser QA, thiếu biến GOAL_GAP_BROWSER_QA=true.
- `com.theieltsspells.adaptivelearning.application.GoalGapBrowserTests.historicalGradesStartPracticeAndCompletionCloseTheLearningLoop` — opt-in browser QA, thiếu biến GOAL_GAP_BROWSER_QA=true.
- `com.theieltsspells.adaptivelearning.application.GoalGapBrowserTests.interventionAndRecalculationPersistHistoryAndDoNotCountEvidenceTwice` — opt-in browser QA, thiếu biến GOAL_GAP_BROWSER_QA=true.
- `com.theieltsspells.adaptivelearning.application.GoalGapBrowserTests.managementMutationsRequireAdminAndValidEvidence` — opt-in browser QA, thiếu biến GOAL_GAP_BROWSER_QA=true.
- `com.theieltsspells.adaptivelearning.application.GoalGapBrowserTests.notebookReviewRechecksResultVisibilityAndNeverUpdatesMastery` — opt-in browser QA, thiếu biến GOAL_GAP_BROWSER_QA=true.
- `com.theieltsspells.adaptivelearning.application.GoalGapBrowserTests.placementRejectsAnotherLearnersAttemptAndWrongVersion` — opt-in browser QA, thiếu biến GOAL_GAP_BROWSER_QA=true.
- `com.theieltsspells.adaptivelearning.application.GoalGapBrowserTests.placementSourceSurvivesRefreshWithoutDuplicatingEvidence` — opt-in browser QA, thiếu biến GOAL_GAP_BROWSER_QA=true.
- `com.theieltsspells.adaptivelearning.application.GoalGapBrowserTests.refreshDoesNotExposeGradesUntilTheAssignmentAllowsResults` — opt-in browser QA, thiếu biến GOAL_GAP_BROWSER_QA=true.
- `com.theieltsspells.adaptivelearning.application.GoalGapBrowserTests.serveGoalGap` — opt-in browser QA, thiếu biến GOAL_GAP_BROWSER_QA=true.
- `com.theieltsspells.adaptivelearning.application.GoalGapBrowserTests.studentJourneyAndNotebookAreOwnedAndGroupTheWholeEvidenceSet` — opt-in browser QA, thiếu biến GOAL_GAP_BROWSER_QA=true.
- `com.theieltsspells.adaptivelearning.application.GoalGapBrowserTests.studioModelWritesValidateCyclesAndPersistAudit` — opt-in browser QA, thiếu biến GOAL_GAP_BROWSER_QA=true.
- `com.theieltsspells.adaptivelearning.application.GoalGapBrowserTests.studioQuestionOverridesRestoreFallbackAndRejectUnknownQuestions` — opt-in browser QA, thiếu biến GOAL_GAP_BROWSER_QA=true.
- `com.theieltsspells.adaptivelearning.application.GoalGapBrowserTests.studioSimulationUsesRealKernelAndDoesNotWriteLearnerData` — opt-in browser QA, thiếu biến GOAL_GAP_BROWSER_QA=true.
- `com.theieltsspells.adaptivelearning.application.GoalGapBrowserTests.v2EngineSimulationReplayAndRollbackUseTheSameKernel` — opt-in browser QA, thiếu biến GOAL_GAP_BROWSER_QA=true.

18 test thuộc lớp GoalGapBrowserTests mới (17 test kế thừa và serveGoalGap), cộng 1 test v2 mới được kế thừa trong AdaptiveStudioBrowserQaTests. Các test kế thừa có dùng PostgreSQL nhưng là bản chạy lặp trong chế độ browser QA. AdaptiveEvidenceSourceMigrationTests và lớp AdaptiveLearningIntegrationTests gốc không bị skip; V134 đã chạy trong PostgreSQL.

## Kết quả chạy lại trong 2b

Đã bật `GOAL_GAP_BROWSER_QA=true` và `ADAPTIVE_STUDIO_UI_QA=true`, chạy bằng Docker/Testcontainers với PostgreSQL thật. Sau khi thêm test tích hợp 2b vào lớp gốc, mỗi lớp opt-in hiện có 19 test: cả hai lớp đều đạt 19/19, 0 lỗi, 0 skip. Vì vậy 19 trường hợp tăng thêm nêu trên đã được thực thi, kể cả các bản kế thừa dùng PostgreSQL/V134. E2E Main Web và Management Web cũng đã sử dụng các server fixture này.

Bốn test live SePay sandbox vẫn giữ điều kiện opt-in và không được bật trong công việc adaptive learning. Chúng không kiểm tra V134 hay PostgreSQL adaptive; không thực hiện giao dịch tài chính thật để kiểm thử 2b.

Toàn bộ backend cuối: 119 lớp, 654 test; 650 đạt, 0 failures/errors, 4 skip nêu trên; `mvn -q verify` kết thúc exit 0.
