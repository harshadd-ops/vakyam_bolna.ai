package com.demo.opencv.fragments;

import android.content.Context;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.content.res.ColorStateList;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.demo.opencv.AI.HelpStatus;
import com.demo.opencv.R;
import com.demo.opencv.VakyamLogoLockupDrawable;
import com.demo.opencv.VakyamStartupSplashView;

public class home_page_display extends Fragment {

    public interface HomeActions {
        void onHomeQuickChat();
        void onHomeTalk();
        void onHomeCalibrate();
        void onHomeCall();
    }

    private HomeActions listener;
    private View homeActions;
    private ImageView homeWordmark;
    @Nullable
    private VakyamLogoLockupDrawable lockupDrawable;
    private View quickChatCard;
    private View talkCard;
    private View callCard;
    private View helpStatus;
    private TextView helpTitle;
    private TextView helpTime;
    private float animatorScale = 1f;
    private final PathInterpolator pressSettle = new PathInterpolator(0.2f, 0f, 0f, 1f);
    private static final long HELP_TICK_MS = 15_000L;
    private final Runnable revealActions = this::revealActions;
    private final HelpStatus.Listener helpListener = state -> {
        View v = getView();
        if (v != null) v.post(this::renderHelp);
    };
    private final Runnable helpTick = new Runnable() {
        @Override public void run() {
            renderHelp();
            View v = getView();
            if (v != null && HelpStatus.INSTANCE.getCurrent() != null) v.postDelayed(this, HELP_TICK_MS);
        }
    };

    @Override
    public void onAttach(@NonNull Context context) {
        super.onAttach(context);
        if (context instanceof HomeActions) listener = (HomeActions) context;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.home_page_fragment, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        animatorScale = Settings.Global.getFloat(view.getContext().getContentResolver(),
                Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        homeActions = view.findViewById(R.id.homeActions);
        homeWordmark = view.findViewById(R.id.homeWordmark);
        quickChatCard = view.findViewById(R.id.quickChatCard);
        talkCard = view.findViewById(R.id.talkCard);
        callCard = view.findViewById(R.id.callCard);
        helpStatus = view.findViewById(R.id.helpStatus);
        helpTitle = view.findViewById(R.id.helpStatusTitle);
        helpTime = view.findViewById(R.id.helpStatusTime);

        if (homeWordmark != null) {
            lockupDrawable = new VakyamLogoLockupDrawable();
            homeWordmark.setImageDrawable(lockupDrawable);
            homeWordmark.setOnClickListener(v -> {
                if (lockupDrawable != null) {
                    lockupDrawable.playArrivalPulse();
                }
            });
        }

        bindCard(quickChatCard, () -> { if (listener != null) listener.onHomeQuickChat(); });
        bindCard(talkCard, () -> { if (listener != null) listener.onHomeTalk(); });
        bindCard(callCard, () -> { if (listener != null) listener.onHomeCall(); });
        if (helpStatus != null) helpStatus.setOnClickListener(v -> HelpStatus.clear()); // they have arrived

        if (VakyamStartupSplashView.isRunning() && homeActions != null) {
            homeActions.setAlpha(0f);
            homeActions.setTranslationY(24f);
            if (homeWordmark != null) homeWordmark.setAlpha(0f);
            VakyamStartupSplashView.runWhenEnded(revealActions);
        } else if (lockupDrawable != null && homeWordmark != null && animatorScale > 0f) {
            homeWordmark.post(() -> {
                if (lockupDrawable != null && homeWordmark != null && homeWordmark.isAttachedToWindow()) {
                    lockupDrawable.playArrivalPulse();
                }
            });
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        HelpStatus.INSTANCE.addListener(helpListener);
        View v = getView();
        if (v != null) {
            v.removeCallbacks(helpTick);
            v.post(helpTick);
        }
    }

    @Override
    public void onPause() {
        HelpStatus.INSTANCE.removeListener(helpListener);
        View v = getView();
        if (v != null) v.removeCallbacks(helpTick);
        super.onPause();
    }

    @Override
    public void onDestroyView() {
        VakyamStartupSplashView.clearEndListener(revealActions);
        homeActions = null;
        homeWordmark = null;
        quickChatCard = null;
        talkCard = null;
        callCard = null;
        helpStatus = null;
        helpTitle = null;
        helpTime = null;
        super.onDestroyView();
    }

    /** Live aim: 1 left, 2 right, 3 up. */
    public void setAim(int gazeType, int closePercent) {
        if (quickChatCard == null) return;
        paint(quickChatCard, gazeType == 1);
        paint(talkCard, gazeType == 2);
        paint(callCard, gazeType == 3);
    }

    private void renderHelp() {
        if (helpStatus == null || !isAdded()) return;
        HelpStatus.State state = HelpStatus.INSTANCE.getCurrent();
        boolean show = state != null;
        helpStatus.setVisibility(show ? View.VISIBLE : View.GONE);
        // A landscape phone has no room for the wordmark as well as the status
        boolean landscape = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        if (homeWordmark != null) homeWordmark.setVisibility(show && landscape ? View.GONE : View.VISIBLE);
        if (!show) return;

        long now = System.currentTimeMillis();
        Integer minutes = state.minutesLeft(now);
        String name = state.getName();
        switch (state.getPhase()) {
            case CALLING:
                helpTitle.setText(getString(R.string.Help_Calling, name));
                helpTime.setText("");
                break;
            case NOT_COMING:
                helpTitle.setText(getString(R.string.Help_NotComing, name));
                helpTime.setText("");
                break;
            case COMING:
            default:
                helpTitle.setText(getString(R.string.Help_Coming, name));
                helpTime.setText(minutes != null && minutes > 0 ? getString(R.string.Help_MinutesLeft, minutes) : "");
                break;
        }
        helpTime.setVisibility(helpTime.length() > 0 ? View.VISIBLE : View.GONE);
        helpStatus.setContentDescription(helpTitle.getText() + (helpTime.length() > 0 ? ", " + helpTime.getText() : ""));
    }

    private void revealActions() {
        if (homeActions == null || !isAdded()) return;
        if (animatorScale == 0f) {
            homeActions.setAlpha(1f);
            homeActions.setTranslationY(0f);
            if (homeWordmark != null) homeWordmark.setAlpha(1f);
            return;
        }
        if (homeWordmark != null) {
            homeWordmark.animate().cancel();
            homeWordmark.setAlpha(1f);
            if (lockupDrawable != null && homeWordmark.isAttachedToWindow()) {
                lockupDrawable.playArrivalPulse();
            }
        }
        homeActions.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(320)
                .setInterpolator(new PathInterpolator(0.22f, 1f, 0.36f, 1f))
                .start();
    }

    private void bindCard(View card, Runnable action) {
        if (card == null) return;
        card.setOnClickListener(v -> action.run());
        card.setOnTouchListener((v, event) -> {
            if (animatorScale == 0f) return false;
            int actionMasked = event.getActionMasked();
            if (actionMasked == MotionEvent.ACTION_DOWN) {
                v.animate().scaleX(0.98f).scaleY(0.98f).setDuration(100).setInterpolator(pressSettle).start();
            } else if (actionMasked == MotionEvent.ACTION_UP || actionMasked == MotionEvent.ACTION_CANCEL) {
                v.animate().scaleX(1f).scaleY(1f).setDuration(180).setInterpolator(pressSettle).start();
            }
            return false;
        });
    }

    private void paint(View card, boolean aiming) {
        if (card == null || card.isActivated() == aiming) return;
        card.setBackgroundResource(aiming ? R.drawable.gaze_option_bg_selected : R.drawable.bg_home_aim);
        card.setActivated(aiming);
        int on = ContextCompat.getColor(card.getContext(), R.color.vk_on_select);
        int ink = ContextCompat.getColor(card.getContext(), R.color.vk_ink);
        int soft = ContextCompat.getColor(card.getContext(), R.color.vk_ink_soft);
        int blue = ContextCompat.getColor(card.getContext(), R.color.vk_accent_blue);
        int track = ContextCompat.getColor(card.getContext(), R.color.vk_track);
        float density = card.getResources().getDisplayMetrics().density;
        tint(card, aiming, on, ink, soft, blue, track, density);
    }

    private void tint(View view, boolean aiming, int on, int ink, int soft, int blue, int track, float density) {
        if ("well".equals(view.getTag()) && view.getBackground() != null) {
            // The handset's round well fades on sienna so the cream handset stands out
            view.getBackground().mutate().setAlpha(aiming ? 46 : 255);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                tint(group.getChildAt(i), aiming, on, ink, soft, blue, track, density);
            }
        }
        if (view instanceof TextView) {
            float sp = ((TextView) view).getTextSize() / density;
            ((TextView) view).setTextColor(aiming ? on : (sp >= 17f ? ink : soft));
        } else if (view instanceof ImageView) {
            ImageView image = (ImageView) view;
            if (aiming) image.setColorFilter(on);
            else image.clearColorFilter();
        } else if (view instanceof ProgressBar) {
            ProgressBar bar = (ProgressBar) view;
            bar.setProgressTintList(ColorStateList.valueOf(aiming ? on : blue));
            bar.setProgressBackgroundTintList(ColorStateList.valueOf(aiming ? 0x66F7EDDC : track));
        }
    }
}
