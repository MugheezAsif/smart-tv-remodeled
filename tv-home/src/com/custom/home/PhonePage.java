package com.custom.home;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Shows the QR code a phone scans to send notes, photos and settings to the TV. */
final class PhonePage extends Page {

    private final FrameLayout qrCard;
    private final ImageView qr;
    private final TextView url, stats, noNet;
    private final TextView newCode;
    private Bitmap qrBitmap;
    private String qrFor;

    PhonePage(Context c, Host host) {
        super(c, host, "Phone");
        LinearLayout r = new NoOverlap(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setPadding(Ui.dp(8), Ui.dp(22), 0, 0);

        qrCard = new FrameLayout(c);
        qrCard.setTag("card");
        GradientDrawable white = new GradientDrawable();
        white.setColor(0xFFFFFFFF);
        white.setCornerRadius(Ui.dp(22));
        qrCard.setBackground(white);
        qr = new ImageView(c);
        qr.setScaleType(ImageView.ScaleType.FIT_CENTER);
        qrCard.addView(qr, new FrameLayout.LayoutParams(Ui.dp(188), Ui.dp(188), Gravity.CENTER));
        noNet = Widget.text(c, 13, 600, 0xFF0B0D12);
        noNet.setSingleLine(false);
        noNet.setGravity(Gravity.CENTER);
        noNet.setText("The TV isn't connected to a network");
        noNet.setVisibility(GONE);
        qrCard.addView(noNet, new FrameLayout.LayoutParams(Ui.dp(160), -2, Gravity.CENTER));
        r.addView(qrCard, new LinearLayout.LayoutParams(Ui.dp(212), Ui.dp(212)));

        LinearLayout col = new NoOverlap(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setTag("card");
        TextView head = Widget.text(c, 20, 600, Ui.INK);
        head.setText("Send things from your phone");
        col.addView(head);
        String[] steps = {"Point your phone's camera at the code", "Open the link that appears",
                "Send a note, photos, or change the weather city, countdown and world clocks"};
        for (int i = 0; i < steps.length; i++) {
            LinearLayout step = new LinearLayout(c);
            step.setOrientation(LinearLayout.HORIZONTAL);
            TextView n = Widget.text(c, 12, 700, 0xFF0B0D12);
            n.setText(String.valueOf(i + 1));
            n.setGravity(Gravity.CENTER);
            GradientDrawable dot = new GradientDrawable();
            dot.setShape(GradientDrawable.OVAL);
            dot.setColor(0xE6FFFFFF);
            n.setBackground(dot);
            step.addView(n, new LinearLayout.LayoutParams(Ui.dp(22), Ui.dp(22)));
            TextView t = Widget.text(c, 14, 500, Ui.INK_SOFT);
            t.setSingleLine(false);
            t.setText(steps[i]);
            t.setPadding(Ui.dp(12), Ui.dp(2), 0, 0);
            step.addView(t, new LinearLayout.LayoutParams(Ui.dp(400), -2));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.topMargin = Ui.dp(i == 0 ? 18 : 12);
            col.addView(step, lp);
        }
        stats = Widget.text(c, 12, 500, Ui.INK_MUTE);
        stats.setPadding(0, Ui.dp(22), 0, 0);
        col.addView(stats);
        url = Widget.text(c, 11, 500, Ui.INK_FAINT);
        url.setPadding(0, Ui.dp(4), 0, 0);
        col.addView(url);
        TextView safe = Widget.text(c, 11, 500, Ui.INK_FAINT);
        safe.setText("Only works on your home Wi-Fi. Nothing leaves your network.");
        safe.setPadding(0, Ui.dp(2), 0, 0);
        col.addView(safe);

        newCode = Widget.text(c, 13, 600, Ui.INK);
        newCode.setText("Make a new code");
        newCode.setFocusable(true);
        newCode.setClickable(true);
        newCode.setPadding(Ui.dp(16), Ui.dp(9), Ui.dp(16), Ui.dp(9));
        final GradientDrawable pill = new GradientDrawable();
        pill.setCornerRadius(Ui.dp(18));
        pill.setColor(0x26FFFFFF);
        newCode.setBackground(pill);
        newCode.setOnFocusChangeListener((v, has) -> {
            pill.setColor(has ? 0xFFFFFFFF : 0x26FFFFFF);
            newCode.setTextColor(has ? 0xFF0B0D12 : Ui.INK);
            newCode.animate().scaleX(has ? 1.05f : 1f).scaleY(has ? 1.05f : 1f).setDuration(200).setInterpolator(EASE).start();
        });
        newCode.setOnClickListener(v -> {
            PhoneServer.newKey(getContext());
            build();
            qrCard.setScaleX(0.94f);
            qrCard.setScaleY(0.94f);
            qrCard.animate().scaleX(1f).scaleY(1f).setDuration(420).setInterpolator(new android.view.animation.OvershootInterpolator(1.6f)).start();
        });
        newCode.setOnKeyListener((v, code, e) -> {
            if (e.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (code == KeyEvent.KEYCODE_DPAD_LEFT) { host.onPageExitLeft(); return true; }
            return code == KeyEvent.KEYCODE_DPAD_RIGHT || code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN;
        });
        TextView hint = Widget.text(c, 11, 500, Ui.INK_FAINT);
        hint.setText("Old links stop working");
        hint.setPadding(Ui.dp(12), 0, 0, 0);
        LinearLayout btnRow = new LinearLayout(c);
        btnRow.setGravity(Gravity.CENTER_VERTICAL);
        btnRow.addView(newCode);
        btnRow.addView(hint);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-2, -2);
        blp.topMargin = Ui.dp(18);
        col.addView(btnRow, blp);
        col.setClipChildren(false);
        col.setClipToPadding(false);
        btnRow.setClipChildren(false);
        btnRow.setClipToPadding(false);

        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
        clp.leftMargin = Ui.dp(36);
        clp.topMargin = Ui.dp(4);
        r.addView(col, clp);
        r.setClipChildren(false);
        r.setClipToPadding(false);
        content.addView(r);
        android.os.Looper.myQueue().addIdleHandler(() -> { if (!open) build(); return false; });
    }

    @Override
    void build() {
        Context c = getContext();
        String link = PhoneServer.url(c);
        if (link == null) {
            noNet.setVisibility(VISIBLE);
            url.setText("");
            qr.setImageDrawable(null);
            qrFor = null;
        } else if (!link.equals(qrFor)) {
            // Only redrawn when the address or key changes.
            if (qrBitmap != null) {
                qr.setImageDrawable(null);
                qrBitmap.recycle();
            }
            qrFor = link;
            noNet.setVisibility(GONE);
            QrCode code = QrCode.encode(link);
            int scale = Math.max(1, Ui.dp(188) / (code.size + 8));
            qrBitmap = code.toBitmap(scale, 0xFF0B0D12, 0xFFFFFFFF);
            BitmapDrawable d = new BitmapDrawable(getResources(), qrBitmap);
            d.setFilterBitmap(false);   // crisp squares
            qr.setImageDrawable(d);
            url.setText(link);
        }
        int photos = PhoneServer.MyPhotos.count(c), notes = Store.notes(c).size();
        stats.setText("On the TV now: " + photos + (photos == 1 ? " photo" : " photos") + " · "
                + notes + (notes == 1 ? " note" : " notes") + " · weather for " + Store.city(c).name);
    }

    @Override
    void show() {
        build();   // cheap unless the address changed
        super.show();
    }

    @Override
    View firstFocus() { return newCode; }
}
