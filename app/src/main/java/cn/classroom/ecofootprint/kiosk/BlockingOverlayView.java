package cn.classroom.ecofootprint.kiosk;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import cn.classroom.ecofootprint.R;

public final class BlockingOverlayView extends FrameLayout {
    private final TextView returnButton;

    public BlockingOverlayView(Context context) {
        super(context);
        setClickable(true);
        setFocusable(true);
        setContentDescription("课堂守护中，当前页面已锁定");

        GradientDrawable background = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{Color.parseColor("#082D24"), Color.parseColor("#0D4434"), Color.parseColor("#17614A")});
        setBackground(background);

        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        column.setPadding(dp(48), dp(32), dp(48), dp(32));
        addView(column, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        ImageView icon = new ImageView(context);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(Color.parseColor("#22FFFFFF"));
        icon.setBackground(circle);
        icon.setImageResource(R.drawable.ic_shield);
        icon.setPadding(dp(24), dp(24), dp(24), dp(24));
        icon.setContentDescription("课堂守护");
        column.addView(icon, new LinearLayout.LayoutParams(dp(112), dp(112)));

        TextView title = new TextView(context);
        title.setText("课堂守护中");
        title.setTextColor(Color.WHITE);
        title.setTextSize(34);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        titleParams.topMargin = dp(24);
        column.addView(title, titleParams);

        TextView message = new TextView(context);
        message.setText("当前页面已锁定\n请返回生态足迹课堂继续学习");
        message.setTextColor(Color.parseColor("#CFE9DB"));
        message.setTextSize(20);
        message.setGravity(Gravity.CENTER);
        message.setLineSpacing(dp(5), 1f);
        LinearLayout.LayoutParams messageParams = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        messageParams.topMargin = dp(14);
        column.addView(message, messageParams);

        returnButton = new TextView(context);
        returnButton.setText("返回课堂");
        returnButton.setTextColor(Color.parseColor("#0B3B2E"));
        returnButton.setTextSize(20);
        returnButton.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        returnButton.setGravity(Gravity.CENTER);
        returnButton.setPadding(dp(40), dp(16), dp(40), dp(16));
        GradientDrawable buttonBackground = new GradientDrawable();
        buttonBackground.setShape(GradientDrawable.RECTANGLE);
        buttonBackground.setCornerRadius(dp(18));
        buttonBackground.setColor(Color.parseColor("#F2FBF4"));
        returnButton.setBackground(buttonBackground);
        returnButton.setClickable(true);
        returnButton.setFocusable(true);
        returnButton.setContentDescription("返回课堂");
        LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        buttonParams.topMargin = dp(30);
        column.addView(returnButton, buttonParams);

        TextView footer = new TextView(context);
        footer.setText("专注 · 探究 · 绿色");
        footer.setTextColor(Color.parseColor("#8FC9AD"));
        footer.setTextSize(14);
        footer.setGravity(Gravity.CENTER);
        footer.setLetterSpacing(0.12f);
        LinearLayout.LayoutParams footerParams = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        footerParams.topMargin = dp(22);
        column.addView(footer, footerParams);
    }

    public void setReturnClickListener(OnClickListener listener) {
        returnButton.setOnClickListener(listener);
        setOnClickListener(v -> {
            if (listener != null) listener.onClick(returnButton);
        });
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
