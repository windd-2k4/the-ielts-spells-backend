package com.theieltsspells.aimentor;

import com.theieltsspells.aimentor.application.StudentEconomyService;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.ZoneId;
import java.util.UUID;

/**
 * Narrow public API for streak maintenance owned by the AI mentor/economy module.
 * Other modules must use this facade instead of importing an internal application type.
 */
public final class StudentStreakService {

    private StudentStreakService() {
    }

    public static void syncWithFreezeShields(JdbcTemplate jdbc, UUID studentId, ZoneId zone) {
        StudentEconomyService.syncStreakWithFreezeShields(jdbc, studentId, zone);
    }
}
