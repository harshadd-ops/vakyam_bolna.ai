package com.demo.opencv.fragments;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import com.demo.opencv.R;
import com.demo.opencv.UIViewModel;
import com.demo.opencv.UserDataManager;
import com.demo.opencv.textEntry.QuickChatData;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public class quick_chat_display extends Fragment {
    private UIViewModel viewModel;
    Activity mActivity;
    Handler handler;
    Runnable updateUI;
    List<TextView> gazeButtons = new ArrayList<>();
    List<ImageView> gazeIcons = new ArrayList<>();
    private static final int[] GAZE_TO_TILE = {-1, 3, 5, 0, -1, 4, 1, 2};
    private int aimedTile = Integer.MIN_VALUE;
    private static final int[] GAZE_ICON_IDS = {
            R.id.QuickChatUpImage,
            R.id.TextEntryLeftUpImage,
            R.id.QuickChatRightUpImage,
            R.id.QuickChatLeftImage,
            R.id.QuickChatClosedImage,
            R.id.QuickChatRightImage
    };
    public quick_chat_display() {
        // Required empty public constructor
    }
    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mActivity = requireActivity();
        viewModel = new ViewModelProvider(requireActivity()).get(UIViewModel.class);
    }

    public interface QuickChatListener {
        void onQuickChatButtonClicked(int input);
        void onQuickChatButtonContentChanged(String newText);
    }
    QuickChatListener quickChatListener;

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        if (handler != null && updateUI != null) {
            handler.removeCallbacks(updateUI);
        }
    }

    @Override
    public void onAttach(@NonNull Context context) {
        super.onAttach(context);
        // Ensure that the container activity has implemented the callback interface
        try {
            quickChatListener = (QuickChatListener) context;
        } catch (ClassCastException e) {
            throw new ClassCastException(context + " must implement quickChatListener");
        }
    }

    /** The tile you are looking at stays filled, the same way the reference keeps its orange card. */
    public void setAim(int gazeType) {
        if (gazeButtons.isEmpty() || !isAdded()) return;
        int tile = (gazeType >= 0 && gazeType < GAZE_TO_TILE.length) ? GAZE_TO_TILE[gazeType] : -1;
        if (tile == aimedTile) return;
        aimedTile = tile;
        int on = ContextCompat.getColor(requireContext(), R.color.vk_on_select);
        int ink = ContextCompat.getColor(requireContext(), R.color.vk_ink);
        for (int i = 0; i < gazeButtons.size(); i++) {
            TextView target = gazeButtons.get(i);
            if (target == null) continue;
            boolean hot = i == tile;
            int left = target.getPaddingLeft();
            int top = target.getPaddingTop();
            int right = target.getPaddingRight();
            int bottom = target.getPaddingBottom();
            target.setBackgroundResource(hot ? R.drawable.gaze_option_bg_selected : R.drawable.bg_home_aim);
            target.setPadding(left, top, right, bottom);
            target.setActivated(hot);
            target.setTextColor(hot ? on : ink);
            ImageView icon = i < gazeIcons.size() ? gazeIcons.get(i) : null;
            if (icon != null) {
                if (hot) icon.setColorFilter(on);
                else icon.clearColorFilter();
            }
        }
    }

    private void setText(TextView textView, String string) {
        if (textView == null) return;
        if (string != null && !Objects.equals(string, "") && TextUtils.isDigitsOnly(string)) {
            try {
                textView.setText(Integer.parseInt(string)); // set string resource
                return;
            } catch (Exception ignored) {
                // Not a valid string resource ID, fall through
            }
        }
        textView.setText(string != null ? string : ""); // set the original string
    }

    @Override
    public void onViewCreated(@NonNull View view, Bundle savedInstanceState) {

        UserDataManager userDataManager = (UserDataManager) requireActivity().getApplication();
        gazeButtons.clear();
        gazeButtons.add(view.findViewById(R.id.QuickChatUp));
        gazeButtons.add(view.findViewById(R.id.QuickChatLeftUp));
        gazeButtons.add(view.findViewById(R.id.QuickChatRightUp));
        gazeButtons.add(view.findViewById(R.id.QuickChatLeft));
        gazeButtons.add(view.findViewById(R.id.QuickChatClosed));
        gazeButtons.add(view.findViewById(R.id.QuickChatRight));
        gazeIcons.clear();
        for (int id : GAZE_ICON_IDS) gazeIcons.add(view.findViewById(id));

        for (int i = 0; i < gazeButtons.size(); i++) { // add click listeners for the eye gesture buttons
            int finalI = i;
            TextView btn = gazeButtons.get(i);
            if (btn != null) {
                btn.setOnClickListener(v -> quickChatListener.onQuickChatButtonClicked(finalI));
            }
        }

        viewModel.getSelectedItem().observe(getViewLifecycleOwner(), item -> {
            if (item == null) return;
            QuickChatData quickChatData = item.quickChatData;
            if (quickChatData != null && quickChatData.texts != null) {
                for (int i = 0; i < 6; i++) {
                    if (i < gazeButtons.size() && i < quickChatData.texts.length) {
                        setText(gazeButtons.get(i), quickChatData.texts[i]);
                    }
                }
            }
            if (item.DetectionOutput != null) {
                int gesture = item.DetectionOutput.gestureOutput;
                int tile = (gesture >= 0 && gesture < GAZE_TO_TILE.length) ? GAZE_TO_TILE[gesture] : -1;
                if (tile >= 0 && tile < gazeButtons.size()) setAim(gesture);
            }
        });
    }
    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        // Inflate the layout for this fragment
        return inflater.inflate(R.layout.quick_chat_fragment, container, false);
    }
}