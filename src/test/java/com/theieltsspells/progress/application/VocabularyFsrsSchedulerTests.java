package com.theieltsspells.progress.application;

import com.theieltsspells.progress.application.dto.VocabularyReviewRating;
import io.github.openspacedrepetition.Card;
import io.github.openspacedrepetition.State;
import org.junit.jupiter.api.Test;
import java.time.Duration;
import java.time.Instant;
import static org.assertj.core.api.Assertions.*;

class VocabularyFsrsSchedulerTests {
    private final VocabularyFsrsScheduler scheduler = new VocabularyFsrsScheduler();
    private final Instant now = Instant.parse("2026-12-11T00:00:00Z");

    @Test void usesFsrs6ReferenceInitialStatesAndShortLearningSteps() {
        Card fresh = Card.builder().cardId(1).due(now).build();
        Card again = scheduler.review(fresh, VocabularyReviewRating.AGAIN, now);
        Card good = scheduler.review(fresh, VocabularyReviewRating.GOOD, now);
        Card easy = scheduler.review(fresh, VocabularyReviewRating.EASY, now);
        assertThat(again.getStability()).isEqualTo(0.2172);
        assertThat(good.getStability()).isEqualTo(3.2602);
        assertThat(easy.getStability()).isEqualTo(16.1507);
        assertThat(again.getDue()).isEqualTo(now.plusSeconds(60));
        assertThat(good.getDue()).isEqualTo(now.plusSeconds(600));
        assertThat(easy.getDue()).isEqualTo(now.plus(Duration.ofDays(16)));
        assertThat(easy.getState()).isEqualTo(State.REVIEW);
        assertThat(fresh.getLastReview()).isNull();
        assertThat(fresh.getStability()).isNull();
    }

    @Test void retrievabilityDecaysAndForgottenCardsRelearnInsteadOfUsingFixedDayBuckets() {
        Card review = Card.builder().cardId(1).state(State.REVIEW).stability(10.0).difficulty(5.0)
                .lastReview(now.minus(Duration.ofDays(10))).due(now).build();
        assertThat(scheduler.retrievability(review, now)).isCloseTo(.9, within(1e-9));
        assertThat(scheduler.retrievability(review, now.plus(Duration.ofDays(10)))).isLessThan(.9);
        Card forgotten = scheduler.review(review, VocabularyReviewRating.AGAIN, now);
        Card remembered = scheduler.review(review, VocabularyReviewRating.GOOD, now);
        assertThat(forgotten.getState()).isEqualTo(State.RELEARNING);
        assertThat(forgotten.getDue()).isEqualTo(now.plusSeconds(600));
        assertThat(remembered.getStability()).isGreaterThan(review.getStability());
        assertThat(forgotten.getStability()).isLessThan(remembered.getStability());
        assertThat(forgotten.getDifficulty()).isGreaterThan(remembered.getDifficulty());
    }

    @Test void longMixedHistoryKeepsFiniteValidMemoryStates() {
        Card card = Card.builder().cardId(1).due(now).build();
        Instant reviewed = now;
        for (int i = 0; i < 100; i++) {
            var rating = VocabularyReviewRating.values()[i % 4];
            card = scheduler.review(card, rating, reviewed);
            assertThat(card.getStability()).isFinite().isPositive();
            assertThat(card.getDifficulty()).isBetween(1.0, 10.0);
            assertThat(card.getDue()).isAfter(reviewed);
            reviewed = card.getDue().plusSeconds(3600);
        }
    }
}
