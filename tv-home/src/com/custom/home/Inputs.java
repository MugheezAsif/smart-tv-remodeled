package com.custom.home;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.text.TextUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The TV's own inputs (HDMI ports, antenna, AV) as tiles that open in TCL's live-TV player. */
final class Inputs {
    private Inputs() {}

    static final String PLAYER = "com.tcl.tv";

    static List<Apps.App> query(Context c) {
        List<Apps.App> out = new ArrayList<>();
        try {
            TvInputManager tm = (TvInputManager) c.getSystemService(Context.TV_INPUT_SERVICE);
            if (tm == null) return out;
            List<TvInputInfo> all = tm.getTvInputList();
            // Devices on HDMI-CEC appear as child inputs named after the device (e.g. "PlayStation 5").
            Map<String, String> deviceName = new HashMap<>();
            for (TvInputInfo i : all) {
                if (i.getParentId() != null) {
                    CharSequence l = i.loadLabel(c);
                    if (!TextUtils.isEmpty(l)) deviceName.put(i.getParentId(), l.toString());
                }
            }
            boolean haveTuner = false;
            for (TvInputInfo i : all) {
                if (i.getParentId() != null) continue;
                int type = i.getType();
                boolean tuner = type == TvInputInfo.TYPE_TUNER;
                if (!i.isPassthroughInput() && !tuner) continue;
                if (!tuner && !i.getServiceInfo().packageName.startsWith("com.tcl")) continue;
                if (tuner && haveTuner) continue;   // the TV lists more than one tuner service
                if (tuner) haveTuner = true;
                Apps.App a = new Apps.App();
                a.isInput = true;
                a.pkg = "input:" + i.getId();
                CharSequence custom = i.loadCustomLabel(c);
                CharSequence label = !TextUtils.isEmpty(custom) ? custom : i.loadLabel(c);
                a.label = tuner ? "TV" : TextUtils.isEmpty(label) ? "Input" : label.toString();
                String dev = deviceName.get(i.getId());
                int state = TvInputManager.INPUT_STATE_CONNECTED;
                try { state = tm.getInputState(i.getId()); } catch (Throwable ignored) { }
                a.status = dev != null ? dev
                        : tuner ? "Antenna"
                        : state == TvInputManager.INPUT_STATE_DISCONNECTED ? "Nothing connected"
                        : state == TvInputManager.INPUT_STATE_CONNECTED_STANDBY ? "Standby" : "Connected";
                if (tuner) {
                    a.launch = new Intent(Intent.ACTION_VIEW)
                            .setDataAndType(TvContract.buildChannelsUriForInput(i.getId()), "vnd.android.cursor.dir/channel");
                } else {
                    a.launch = new Intent(Intent.ACTION_VIEW)
                            .setDataAndType(TvContract.buildChannelUriForPassthroughInput(i.getId()), "vnd.android.cursor.item/channel");
                }
                a.launch.setPackage(PLAYER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                a.color = tuner ? 0xFF2BB3A3 : type == TvInputInfo.TYPE_HDMI ? 0xFF5B7CFA : 0xFFB07CFA;
                a.art = art(c, a, tuner ? R.drawable.ic_antenna : R.drawable.ic_input);
                out.add(a);
            }
        } catch (Throwable ignored) {
            // No TV input service: no inputs page content.
        }
        Collections.sort(out, (x, y) -> rank(x).compareTo(rank(y)));
        return out;
    }

    private static String rank(Apps.App a) {
        return (a.label.startsWith("HDMI") ? "0" : a.label.equals("TV") ? "1" : "2") + a.label;
    }

    /** A square tile: soft colour gradient, the input's icon and its name. */
    static Bitmap art(Context c, Apps.App a, int iconRes) {
        int s = TileView.ART_PX;
        Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(0, 0, s, s, Ui.darken(a.color, 0.42f), Ui.darken(a.color, 0.14f), Shader.TileMode.CLAMP));
        cv.drawRect(0, 0, s, s, p);
        p.setShader(new LinearGradient(0, 0, 0, s * 0.5f, 0x22FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        cv.drawRect(0, 0, s, s * 0.5f, p);
        p.setShader(null);
        Drawable d = c.getDrawable(iconRes).mutate();
        d.setTint(0xFFFFFFFF);
        int is = Math.round(s * 0.28f);
        d.setBounds((s - is) / 2, Math.round(s * 0.24f), (s + is) / 2, Math.round(s * 0.24f) + is);
        d.draw(cv);
        p.setColor(0xFFFFFFFF);
        p.setTypeface(Ui.inter(c, 600, true));
        p.setTextSize(s * 0.15f);
        p.setTextAlign(Paint.Align.CENTER);
        cv.drawText(a.label, s / 2f, s * 0.78f, p);
        return b;
    }
}
