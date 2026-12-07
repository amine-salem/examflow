package tn.examflow.session.v1.monitoring;

public class CheatPolicy {

    public enum Decision { NONE, WARNING, ALERT }

    private final int tabSwitchWarn;
    private final int tabSwitchAlert;
    private final int pasteAlert;

    public CheatPolicy(int tabSwitchWarn, int tabSwitchAlert, int pasteAlert) {
        this.tabSwitchWarn = tabSwitchWarn;
        this.tabSwitchAlert = tabSwitchAlert;
        this.pasteAlert = pasteAlert;
    }

    // tabSwitchCount = total tab switches of this student so far
    public Decision onTabSwitch(int tabSwitchCount) {
        if (tabSwitchCount >= tabSwitchAlert) return Decision.ALERT;
        if (tabSwitchCount >= tabSwitchWarn) return Decision.WARNING;
        return Decision.NONE;
    }

    // pasteCount = total pastes of this student so far
    public Decision onPaste(int pasteCount) {
        if (pasteCount >= pasteAlert) return Decision.ALERT;
        return Decision.NONE;
    }
}