package tn.examflow.simulator;

import org.junit.jupiter.api.Test;
import tn.examflow.session.v1.ActivityType;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Simulator unit test from the plan: the cheater profile produces TAB_HIDDEN and
 * PASTE; a normal student only heartbeats.
 */
class StudentActivityPlanTest {

    @Test
    void cheater_produces_tab_hidden_and_paste() {
        StudentActivityPlan plan = new StudentActivityPlan(true);

        assertThat(plan.cheater()).isTrue();
        assertThat(plan.heartbeatType()).isEqualTo(ActivityType.ACTIVITY_TYPE_HEARTBEAT);
        assertThat(plan.cheatBurstTypes())
                .containsExactly(
                        ActivityType.ACTIVITY_TYPE_TAB_HIDDEN,
                        ActivityType.ACTIVITY_TYPE_PASTE);
    }

    @Test
    void normal_student_only_heartbeats() {
        StudentActivityPlan plan = new StudentActivityPlan(false);

        assertThat(plan.cheater()).isFalse();
        assertThat(plan.heartbeatType()).isEqualTo(ActivityType.ACTIVITY_TYPE_HEARTBEAT);
        assertThat(plan.cheatBurstTypes()).isEqualTo(List.of());
    }
}
