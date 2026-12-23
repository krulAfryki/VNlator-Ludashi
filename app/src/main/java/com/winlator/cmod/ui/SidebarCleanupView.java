package com.winlator.cmod.ui;

import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.drawable.GradientDrawable;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.preference.PreferenceManager;

import com.winlator.cmod.R;
import com.winlator.cmod.XServerDisplayActivity;
import com.winlator.cmod.container.Container;

public class SidebarCleanupView extends View {
    private static final String TAG_HUD_OPTIONS = "winz-hud-options-v2";

    private int hudBindAttempts;
    private boolean hudExtrasBound;

    public SidebarCleanupView(Context context) {
        super(context);
    }

    public SidebarCleanupView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    public SidebarCleanupView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        post(this::polishUi);
        postDelayed(this::polishUi, 80);
        postDelayed(this::polishUi, 650);
        postDelayed(this::bindHudExtras, 650);
    }

    private void polishUi() {
        View root = getRootView();
        hideRenderingSectionLabels(root);

        View savePreset = root.findViewById(R.id.BTSaveGraphicsPreset);
        if (savePreset != null) savePreset.setVisibility(GONE);

        compactHudStyle(root);
        compactControlsSelector(root);
        tuneNeutralRail(root);
    }

    private void compactHudStyle(View root) {
        Spinner spinner = root.findViewById(R.id.SPHudStyle);
        if (spinner == null || !(spinner.getParent() instanceof LinearLayout)) return;

        LinearLayout row = (LinearLayout) spinner.getParent();
        row.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);

        for (int i = 0; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            if (child instanceof TextView && child != spinner) {
                ViewGroup.LayoutParams raw = child.getLayoutParams();
                if (raw instanceof LinearLayout.LayoutParams) {
                    LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) raw;
                    lp.width = ViewGroup.LayoutParams.WRAP_CONTENT;
                    lp.weight = 0f;
                    child.setLayoutParams(lp);
                }
                break;
            }
        }

        ViewGroup.LayoutParams raw = spinner.getLayoutParams();
        if (raw instanceof LinearLayout.LayoutParams) {
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) raw;
            lp.width = ViewGroup.LayoutParams.WRAP_CONTENT;
            lp.height = dp(40);
            lp.weight = 0f;
            lp.setMarginStart(dp(12));
            spinner.setLayoutParams(lp);
        }
        spinner.setMinimumWidth(0);
        spinner.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        spinner.setPadding(dp(9), 0, dp(9), 0);
    }

    private void bindHudExtras() {
        if (hudExtrasBound) return;

        XServerDisplayActivity activity = findActivity();
        Container container = activity != null ? activity.getContainer() : null;
        View root = getRootView();
        Spinner style = root.findViewById(R.id.SPHudStyle);
        LinearLayout modernOptions = root.findViewById(R.id.LLModernHudOptions);

        if (activity == null || container == null || style == null || style.getAdapter() == null
                || modernOptions == null) {
            if (hudBindAttempts++ < 40) postDelayed(this::bindHudExtras, 100);
            return;
        }

        if (modernOptions.findViewWithTag(TAG_HUD_OPTIONS) == null) {
            hideLegacyHudRows(root);

            // Only marks the place: HudOptions draws the options and works on the preferences directly.
            View metrics = new View(getContext());
            metrics.setTag(TAG_HUD_OPTIONS);
            modernOptions.addView(metrics, 0, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        hudExtrasBound = true;
        activity.refreshSidebarControls();
    }

    private void hideLegacyHudRows(View root) {
        hideParentRow(root.findViewById(R.id.CBHudFps));
        hideParentRow(root.findViewById(R.id.CBHudGpu));
        hideParentRow(root.findViewById(R.id.CBHudCpuRam));
        hideParentRow(root.findViewById(R.id.CBHudRam));
        hideParentRow(root.findViewById(R.id.CBHudBattTemp));
        hideParentRow(root.findViewById(R.id.CBHudRenderer));
    }

    private void hideParentRow(View child) {
        if (child == null) return;
        Object parent = child.getParent();
        if (parent instanceof View) ((View) parent).setVisibility(GONE);
        else child.setVisibility(GONE);
    }

    private void compactControlsSelector(View root) {
        Spinner spinner = root.findViewById(R.id.SPInputControlsProfile);
        if (spinner == null || !(spinner.getParent() instanceof LinearLayout)) return;

        LinearLayout row = (LinearLayout) spinner.getParent();
        row.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);

        ViewGroup.LayoutParams raw = spinner.getLayoutParams();
        if (raw instanceof LinearLayout.LayoutParams) {
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) raw;
            lp.width = dp(142);
            lp.height = dp(40);
            lp.weight = 0f;
            spinner.setLayoutParams(lp);
        }
        spinner.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        spinner.setPaddingRelative(dp(9), 0, dp(8), 0);

        ImageView settings = root.findViewById(R.id.BTInputControlsSettings);
        if (settings != null) {
            ViewGroup.LayoutParams settingsRaw = settings.getLayoutParams();
            if (settingsRaw instanceof LinearLayout.LayoutParams) {
                LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) settingsRaw;
                lp.setMarginStart(dp(8));
                settings.setLayoutParams(lp);
            }
        }
    }

    private void tuneNeutralRail(View root) {
        String theme = PreferenceManager.getDefaultSharedPreferences(
                getContext().getApplicationContext()).getString("winlator_ui_theme", "black");
        if (!"black".equals(theme) && !"amoled".equals(theme)) return;

        View rail = root.findViewById(R.id.IngameSidebarRail);
        if (rail == null) return;

        int surface = resolveColor(R.attr.ingameSidebarSurface,
                "amoled".equals(theme) ? 0xFF050505 : 0xFF121216);
        int edge = resolveColor(R.attr.ingameSidebarSurfaceVariant,
                "amoled".equals(theme) ? 0xFF0D0D0D : 0xFF1A1A20);

        GradientDrawable background = new GradientDrawable();
        background.setShape(GradientDrawable.RECTANGLE);
        background.setColor(surface);
        background.setStroke(dp(1), edge);
        background.setCornerRadius(dp(22));
        rail.setBackground(background);
        rail.setElevation(dp(8));
        rail.setTranslationZ(dp(2));
    }

    private XServerDisplayActivity findActivity() {
        Context current = getContext();
        while (current instanceof ContextWrapper) {
            if (current instanceof XServerDisplayActivity) return (XServerDisplayActivity) current;
            current = ((ContextWrapper) current).getBaseContext();
        }
        return current instanceof XServerDisplayActivity ? (XServerDisplayActivity) current : null;
    }

    private int resolveColor(int attr, int fallback) {
        TypedValue value = new TypedValue();
        if (getContext().getTheme().resolveAttribute(attr, value, true)) return value.data;
        return fallback;
    }

    private void hideRenderingSectionLabels(View view) {
        Object tag = view.getTag();
        if (tag instanceof String) {
            String value = (String) tag;
            if ("winz-section-PERFORMANCE".equals(value)
                    || "winz-section-IMAGE QUALITY".equals(value)
                    || "winz-section-PRESETS".equals(value)) {
                view.setVisibility(GONE);
                return;
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                hideRenderingSectionLabels(group.getChildAt(i));
            }
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
