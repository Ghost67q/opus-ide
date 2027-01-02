package com.opus.engine.mcp;

import org.json.JSONObject;

import java.io.File;

/**
 * Bridge between the MCP subsystem (engine) and the IDE UI.
 * Anything that needs a screen goes through here; MCP tools
 * never touch UI components directly. Implemented by the app
 * module (McpHostSetup).
 */
public interface McpHost {

    /** Folder of the project open in the IDE, or null. */
    public String currentProjectPath();

    /** Open a project in the UI. */
    public void openProject(String projectPath);

    /**
     * An MCP build is starting: bring the project Build
     * tab to the front so the user watches the same live
     * state/log the tool reports, as if they had tapped
     * Build themselves.
     */
    public void showBuild(String projectPath, String client,
                          String tool, String variant);

    /** Show the create-project assistant/dialog prefilled. */
    public void showCreateProject(JSONObject config, String clientName);

    public interface ConfirmationCallback {
        void onDecision(boolean approved);
    }

    /**
     * Native confirmation dialog with client, project,
     * operation, affected resources and consequences. Must
     * call the callback exactly once (decline on close/expire).
     */
    public void requestConfirmation(JSONObject info,
                                    ConfirmationCallback callback);

    /** Install the APK through the IDE mechanisms (Shizuku/native). */
    public void installApk(File apk);

    /** Discreet user notice. */
    public void notifyUser(String message);

    /**
     * A tool call started/finished: the session notification
     * shows what the AI is doing, updated in place.
     */
    public void mcpActivity(String client, String tool,
                            boolean running);

    /**
     * Post a user notification on behalf of the AI
     * (notify_user tool). Returns posted, coalesced,
     * rate_limited or notifications_off.
     */
    public String postUserNotification(String client,
                                       String title,
                                       String message);

    /** A pending confirmation was decided (dialog,
     *  notification action or expiry): clean up UI. */
    public void confirmationDecided(String confirmationId);

    /** IDE returned to foreground: show dialogs for
     *  confirmations still pending. */
    public void onIdeForeground();

    /**
     * Run here: build Debug and run in the sandbox preview.
     * mode is "isolated", "embedded" or "default" (the IDE
     * setting). Returns the real launch state as JSON:
     * {status, mode, project, fullscreen, taskId?} where
     * status is "building", "running" or "failed" and taskId
     * identifies the preview build/launch when one exists.
     * Never report success for a launch that did not start.
     */
    public JSONObject runPreview(String projectPath, boolean fullscreen,
                                 String mode);

    /** Stop the preview runtime. */
    public void stopPreview();

    /** Open the running preview fullscreen. */
    public void previewFullscreen();

    /** Minimize/restore the preview keeping the app running. */
    public void previewMinimize(boolean minimize);

    /**
     * Structured preview status:
     * {status: stopped|building|running|minimized|fullscreen,
     *  mode: isolated|embedded|none, isolated: boolean,
     *  pid: number|null, stackSize: number,
     *  topActivity: string|null, uptimeMs: number,
     *  project: string|null, fullscreen: boolean,
     *  minimized: boolean}
     */
    public JSONObject previewStatusDetail();

    /**
     * Inspect the guest screen (raw view hierarchy JSON).
     * Implemented by the preview inspector class; the MCP
     * layer only forwards options/result. Never throws:
     * no session becomes a named error in the result.
     */
    public JSONObject previewInspect(JSONObject options);

    /** Search the guest hierarchy; matches only. */
    public JSONObject previewFind(JSONObject query);

    /** Interact with the guest screen (click/input/...). */
    public JSONObject previewAction(JSONObject request);

    /** Simulate a crash of the app running in the preview. */
    public void simulateCrash();

    /**
     * Apply the internet guard live to the running preview
     * (embedded runner or isolated process), no restart.
     * Returns {applied, mode, internet}.
     */
    public JSONObject previewSetInternetLive(boolean allowed);

    /** Stop and relaunch the preview. Returns launch state. */
    public JSONObject previewRestart();

    /** Current IDE theme: mode, dark, accent (#RRGGBB), scale. */
    public JSONObject ideTheme();

    /**
     * Full IDE settings snapshot: theme fields (mode, dark,
     * accent, accentName, accents, scale) plus keepAlive,
     * isolatedPreview, navStyle (floating|flat), glassOpacity,
     * glassBlur, accentTonePrimary/accentToneSecondary
     * (-40..40) and language.
     */
    public JSONObject ideSettings();

    /**
     * Apply IDE settings. Accepts any subset of the
     * ideSettings() keys: mode, accent, scale, keepAlive,
     * isolatedPreview, navStyle, glassOpacity, glassBlur,
     * accentTonePrimary, accentToneSecondary, language.
     * isolatedPreview applies on the next preview launch.
     */
    public void applyIdeSettings(JSONObject settings);
}
