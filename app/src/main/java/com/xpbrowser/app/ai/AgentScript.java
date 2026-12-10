package com.xpbrowser.app.ai;

import android.content.Context;

import com.xpbrowser.app.core.XpLog;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** 读取 assets/xp_agent.js（页面端 AI 操作脚本），只读一次并缓存。 */
final class AgentScript {
    private static String cached;

    private AgentScript() {}

    static synchronized String lib(Context context) {
        if (cached != null) return cached;
        try (InputStream in = context.getApplicationContext().getAssets().open("xp_agent.js")) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            cached = out.toString(StandardCharsets.UTF_8.name());
        } catch (Exception e) {
            XpLog.e("AgentScript", "load xp_agent.js failed", e);
            cached = "";
        }
        return cached;
    }

    /** 先确保脚本已安装（已装则跳过），再执行表达式，返回最后一个表达式的值。 */
    static String wrap(Context context, String expression) {
        return lib(context) + "\n;" + expression;
    }
}
