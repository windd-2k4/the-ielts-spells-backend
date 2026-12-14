package com.theieltsspells.progress.application;

import com.theieltsspells.progress.application.dto.VocabularyReviewRating;
import io.github.openspacedrepetition.Card;
import io.github.openspacedrepetition.Rating;
import io.github.openspacedrepetition.Scheduler;
import org.springframework.stereotype.Component;
import java.time.Instant;

@Component
public class VocabularyFsrsScheduler {
    public static final double DESIRED_RETENTION = 0.9;
    public static final String VERSION = "FSRS-6/java-fsrs-1.0.0";
    // No fuzz: previews and committed schedules agree for the same server timestamp.
    private final Scheduler scheduler = Scheduler.builder().desiredRetention(DESIRED_RETENTION).enableFuzzing(false).build();

    public Card review(Card card, VocabularyReviewRating rating, Instant now) {
        return scheduler.reviewCard(card, Rating.valueOf(rating.name()), now, null).card();
    }

    public Double retrievability(Card card, Instant now) {
        return card.getLastReview() == null ? null : scheduler.getCardRetrievability(card, now);
    }
}
