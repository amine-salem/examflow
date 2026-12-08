package tn.examflow.session.v1.monitoring;

import org.junit.jupiter.api.Test;
import tn.examflow.session.v1.monitoring.CheatPolicy.Decision;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CheatPolicyTest {

    private final CheatPolicy policy = new CheatPolicy(2, 4, 1);

    @Test
    void oneTabSwitchDoesNothing() {
        assertEquals(Decision.NONE, policy.onTabSwitch(1));
    }

    @Test
    void secondTabSwitchGivesWarning() {
        assertEquals(Decision.WARNING, policy.onTabSwitch(2));
    }

    @Test
    void fourthTabSwitchGivesAlert() {
        assertEquals(Decision.ALERT, policy.onTabSwitch(4));
    }

    @Test
    void firstPasteGivesAlert() {
        assertEquals(Decision.ALERT, policy.onPaste(1));
    }

    @Test
    void noPasteDoesNothing() {
        assertEquals(Decision.NONE, policy.onPaste(0));
    }
}