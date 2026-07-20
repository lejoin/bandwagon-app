package com.example.currenttimedialog;

import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.*;

public class KiwiActionsTest {
    @Test public void rejectsUnknownActions() { assertEquals("未知 API 操作", KiwiActions.validate("shellScript/exec", Map.of())); }
    @Test public void classifiesDestructiveActions() {
        assertTrue(KiwiActions.isDestructive(KiwiActions.REINSTALL_OS));
        assertTrue(KiwiActions.isDestructive(KiwiActions.MIGRATE));
        assertFalse(KiwiActions.isDestructive(KiwiActions.SNAPSHOT_LIST));
    }
    @Test public void requiresReinstallOs() { assertEquals("请选择操作系统", KiwiActions.validate(KiwiActions.REINSTALL_OS, Map.of())); }
    @Test public void acceptsCompletePtrRequest() { assertNull(KiwiActions.validate(KiwiActions.SET_PTR, Map.of("ip", "1.2.3.4", "ptr", "host.example.com"))); }
    @Test public void requiresSnapshotToken() { assertEquals("请选择快照", KiwiActions.validate(KiwiActions.SNAPSHOT_RESTORE, Map.of())); }
    @Test public void requiresShellCommand() { assertEquals("请输入要执行的命令", KiwiActions.validate(KiwiActions.BASIC_SHELL_EXEC, Map.of())); }
    @Test public void marksShellAsDestructive() { assertTrue(KiwiActions.isDestructive(KiwiActions.BASIC_SHELL_EXEC)); }
    @Test public void acceptsComplianceQueries() { assertNull(KiwiActions.validate(KiwiActions.POLICY_VIOLATIONS, Map.of())); assertNull(KiwiActions.validate(KiwiActions.SUSPENSION_DETAILS, Map.of())); }
}
