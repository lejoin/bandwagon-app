package com.example.currenttimedialog;

import java.util.Objects;

public final class ServerCredential {
    public final String id;
    public final String name;
    public final String veid;
    public final String apiKey;

    public ServerCredential(String id, String name, String veid, String apiKey) {
        this.id = Objects.requireNonNull(id);
        this.name = name == null ? "" : name.trim();
        this.veid = veid == null ? "" : veid.trim();
        this.apiKey = apiKey == null ? "" : apiKey.trim();
    }

    public static String validationError(String name, String veid, String apiKey) {
        if (veid == null || !veid.trim().matches("[0-9]+")) return "VEID 必须为数字";
        if (apiKey == null || apiKey.trim().length() < 8) return "API Key 格式不正确";
        if (name != null && name.trim().length() > 40) return "名称不能超过 40 个字符";
        return null;
    }
}
