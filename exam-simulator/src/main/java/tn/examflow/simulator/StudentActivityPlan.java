package tn.examflow.simulator;

import tn.examflow.session.v1.ActivityType;

import java.util.ArrayList;
import java.util.List;

/**
 * Which activity types one fake student emits on the LiveExam stream.
 *
 * <p>A normal student only heartbeats. A cheater also sends {@code TAB_HIDDEN}
 * and {@code PASTE} so CheatPolicy raises warnings and alerts in the demo.
 */
public final class StudentActivityPlan {

    private final boolean cheater;

    public StudentActivityPlan(boolean cheater) {
        this.cheater = cheater;
    }

    public boolean cheater() {
        return cheater;
    }

    /**
     * Activity types this student may send besides the periodic heartbeat.
     * Empty for a normal student; {@code TAB_HIDDEN} and {@code PASTE} for a cheater.
     */
    public List<ActivityType> cheatBurstTypes() {
        if (!cheater) {
            return List.of();
        }
        List<ActivityType> types = new ArrayList<>(2);
        types.add(ActivityType.ACTIVITY_TYPE_TAB_HIDDEN);
        types.add(ActivityType.ACTIVITY_TYPE_PASTE);
        return List.copyOf(types);
    }

    /** Every student sends this on the heartbeat cadence (every 5 s). */
    public ActivityType heartbeatType() {
        return ActivityType.ACTIVITY_TYPE_HEARTBEAT;
    }
}
