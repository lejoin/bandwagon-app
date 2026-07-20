package com.example.currenttimedialog;

import java.util.Map;
import java.util.Set;

/** Central registry for actions documented by the KiwiVM API panel. */
public final class KiwiActions {
    public static final String SERVICE_INFO = "getServiceInfo";
    public static final String LIVE_INFO = "getLiveServiceInfo";
    public static final String USAGE = "getRawUsageStats";
    public static final String AVAILABLE_OS = "getAvailableOS";
    public static final String REINSTALL_OS = "reinstallOS";
    public static final String RESET_ROOT_PASSWORD = "resetRootPassword";
    public static final String SET_HOSTNAME = "setHostname";
    public static final String SET_PTR = "setPTR";
    public static final String AVAILABLE_LOCATIONS = "getAvailableLocations";
    public static final String MIGRATE = "migrate";
    public static final String SNAPSHOT_LIST = "snapshot/list";
    public static final String SNAPSHOT_CREATE = "snapshot/create";
    public static final String SNAPSHOT_DELETE = "snapshot/delete";
    public static final String SNAPSHOT_RESTORE = "snapshot/restore";
    public static final String BACKUP_LIST = "backup/list";
    public static final String BACKUP_COPY = "backup/copyToSnapshot";
    public static final String BASIC_SHELL_EXEC = "basicShell/exec";
    public static final String AUDIT_LOG = "getAuditLog";
    public static final String POLICY_VIOLATIONS = "getPolicyViolations";
    public static final String SUSPENSION_DETAILS = "getSuspensionDetails";

    private static final Set<String> ALLOWED = Set.of(
            SERVICE_INFO, LIVE_INFO, USAGE, AVAILABLE_OS, REINSTALL_OS, RESET_ROOT_PASSWORD,
            SET_HOSTNAME, SET_PTR, AVAILABLE_LOCATIONS, MIGRATE, SNAPSHOT_LIST, SNAPSHOT_CREATE,
            SNAPSHOT_DELETE, SNAPSHOT_RESTORE, BACKUP_LIST, BACKUP_COPY,
            BASIC_SHELL_EXEC, AUDIT_LOG, POLICY_VIOLATIONS, SUSPENSION_DETAILS,
            "start", "stop", "restart", "kill");

    private static final Set<String> DESTRUCTIVE = Set.of(
            REINSTALL_OS, MIGRATE, SNAPSHOT_RESTORE, BASIC_SHELL_EXEC, "kill");

    private KiwiActions() {}

    public static boolean isAllowed(String action) { return action != null && ALLOWED.contains(action); }
    public static boolean isDestructive(String action) { return action != null && DESTRUCTIVE.contains(action); }

    public static String validate(String action, Map<String, String> parameters) {
        if (!isAllowed(action)) return "未知 API 操作";
        if (action.equals(REINSTALL_OS) && blank(parameters.get("os"))) return "请选择操作系统";
        if (action.equals(SET_HOSTNAME) && blank(parameters.get("newHostname"))) return "请输入 hostname";
        if (action.equals(SET_PTR) && (blank(parameters.get("ip")) || blank(parameters.get("ptr")))) return "请输入 IP 和 PTR";
        if (action.equals(MIGRATE) && blank(parameters.get("location"))) return "请选择目标机房";
        if ((action.equals(SNAPSHOT_DELETE) || action.equals(SNAPSHOT_RESTORE)) && blank(parameters.get("snapshot"))) return "请选择快照";
        if (action.equals(BASIC_SHELL_EXEC)) {
            String command = parameters.get("command");
            if (blank(command)) return "请输入要执行的命令";
            if (command.length() > 4096) return "命令不能超过 4096 个字符";
        }
        return null;
    }

    private static boolean blank(String value) { return value == null || value.trim().isEmpty(); }
}
