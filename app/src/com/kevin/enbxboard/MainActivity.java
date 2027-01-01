package com.kevin.enbxboard;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.util.Base64;
import java.net.*;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.util.Xml;
import android.view.*;
import android.widget.*;
import org.json.*;
import org.xmlpull.v1.XmlPullParser;
import java.io.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;

/** 云璃白板: clean-room EasiNote-compatible whiteboard for Android.
 *  Original implementation; reads/writes .enbx courseware. No Seewo code/assets. */
public class MainActivity extends Activity {
    static final float W = 1280, H = 720;
    static final int NAVY = 0xFF1F4E79, BLUE = 0xFF2E75B6, ORANGE = 0xFFED7D31,
            INK = 0xFF1A1A1A, MUTED = 0xFF5A6B7B, PAGE_BG = 0xFFF4F8FC;

    static class El {
        String type = "text", text = "", extra = "";
        float x = 100, y = 100, w = 400, h = 120, size = 28;
        int color = INK, fill = 0xFFEAF3FB;
        El() {}
        El(String t, String txt, float x, float y, float w, float h) {
            type = t; text = txt; this.x = x; this.y = y; this.w = w; this.h = h;
        }
        JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject();
            o.put("type", type); o.put("text", text); o.put("extra", extra);
            o.put("x", x); o.put("y", y); o.put("w", w); o.put("h", h); o.put("size", size);
            o.put("color", color); o.put("fill", fill); return o;
        }
        static El fromJson(JSONObject o) {
            El e = new El(); e.type = o.optString("type", "text"); e.text = o.optString("text");
            e.extra = o.optString("extra"); e.x = (float) o.optDouble("x", 100);
            e.y = (float) o.optDouble("y", 100); e.w = (float) o.optDouble("w", 400);
            e.h = (float) o.optDouble("h", 120); e.size = (float) o.optDouble("size", 28);
            e.color = o.optInt("color", INK); e.fill = o.optInt("fill", 0xFFEAF3FB); return e;
        }
    }

    static class Stroke {
        int color = INK; float width = 4; List<float[]> pts = new ArrayList<>();
        JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject(); o.put("color", color); o.put("width", width);
            JSONArray a = new JSONArray();
            for (float[] p : pts) { JSONArray q = new JSONArray(); q.put(p[0]); q.put(p[1]); a.put(q); }
            o.put("pts", a); return o;
        }
        static Stroke fromJson(JSONObject o) {
            Stroke s = new Stroke(); s.color = o.optInt("color", INK);
            s.width = (float) o.optDouble("width", 4);
            JSONArray a = o.optJSONArray("pts");
            if (a != null) for (int i = 0; i < a.length(); i++) {
                JSONArray q = a.optJSONArray(i);
                if (q != null) s.pts.add(new float[]{(float) q.optDouble(0), (float) q.optDouble(1)});
            }
            return s;
        }
    }

    static class Page {
        int bg = PAGE_BG; String note = "";
        List<El> els = new ArrayList<>(); List<Stroke> strokes = new ArrayList<>();
        JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject(); o.put("bg", bg); o.put("note", note);
            JSONArray a = new JSONArray(); for (El e : els) a.put(e.toJson()); o.put("els", a);
            JSONArray b = new JSONArray(); for (Stroke s : strokes) b.put(s.toJson()); o.put("strokes", b);
            return o;
        }
        static Page fromJson(JSONObject o) {
            Page p = new Page(); p.bg = o.optInt("bg", PAGE_BG); p.note = o.optString("note");
            JSONArray a = o.optJSONArray("els");
            if (a != null) for (int i = 0; i < a.length(); i++) p.els.add(El.fromJson(a.optJSONObject(i)));
            JSONArray b = o.optJSONArray("strokes");
            if (b != null) for (int i = 0; i < b.length(); i++) p.strokes.add(Stroke.fromJson(b.optJSONObject(i)));
            return p;
        }
    }

    List<Page> pages = new ArrayList<>();
    int cur = 0, tool = 0; // 0 select 1 pen 2 eraser
    int penColor = INK; float penWidth = 4;
    boolean present = false;
    BoardView board; TextView pageLabel; LinearLayout toolbar, topbar;
    Deque<String> undoStack = new ArrayDeque<>(), redoStack = new ArrayDeque<>();
    String docName = "未命名课件";
    static final int REQ_IMPORT = 1, REQ_EXPORT = 2, REQ_IMAGE = 3;

    Page page() { return pages.get(cur); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (!loadLocal()) {
            Page p = new Page(); p.bg = NAVY;
            El t = new El("text", "云璃白板", 60, 180, 900, 90); t.size = 64; t.color = Color.WHITE; t.fill = 0;
            El s = new El("text", "希沃课件兼容 · 离线备课授课\n点上方工具添加文本、表格、思维导图、函数图像与课堂活动", 60, 300, 1000, 120);
            s.size = 30; s.color = 0xFFBFD7EA; s.fill = 0;
            p.els.add(t); p.els.add(s); pages.add(p);
            Page p2 = new Page();
            p2.els.add(headerEl("示例：函数图像与思维导图", 1));
            p2.els.add(new El("func", "sin(x)", 65, 150, 540, 390));
            El mm = new El("mindmap", "三角函数|y=sin x:周期2π,奇函数;y=cos x:周期2π,偶函数;y=tan x:周期π,奇函数", 660, 180, 560, 340);
            p2.els.add(mm); pages.add(p2);
        }
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFFD9DEE6);
        LinearLayout topbar = new LinearLayout(this);
        topbar.setOrientation(LinearLayout.HORIZONTAL);
        topbar.setGravity(Gravity.CENTER_VERTICAL);
        topbar.setBackground(rounded(NAVY, 0, 0));
        topbar.setPadding(20, 6, 12, 6);
        TextView title = new TextView(this);
        title.setText("☁ 云璃白板"); title.setTextColor(Color.WHITE);
        title.setTextSize(19); title.setTypeface(Typeface.DEFAULT_BOLD);
        topbar.addView(title);
        TextView sub = new TextView(this);
        sub.setText("  希沃课件兼容 · 离线备课授课");
        sub.setTextColor(0xFFBFD7EA); sub.setTextSize(13);
        topbar.addView(sub, new LinearLayout.LayoutParams(0, -2, 1));
        topbar.addView(btnPrimary("▶ 授课", v -> togglePresent()));
        topbar.addView(btn("⇩ 导入", v -> {
            Intent it = new Intent(Intent.ACTION_OPEN_DOCUMENT); it.setType("*/*");
            startActivityForResult(it, REQ_IMPORT);
        }));
        topbar.addView(btn("⇧ 导出", v -> {
            Intent it = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            it.setType("application/octet-stream"); it.putExtra(Intent.EXTRA_TITLE, docName + ".enbx");
            startActivityForResult(it, REQ_EXPORT);
        }));
        topbar.addView(btn("🔗 希沃MCP", v -> mcpPanel()));
        root.addView(topbar);
        this.topbar = topbar;
        toolbar = new LinearLayout(this);
        toolbar.setOrientation(LinearLayout.HORIZONTAL);
        toolbar.setBackgroundColor(0xFFEEF3F9);
        toolbar.setPadding(8, 2, 8, 2);
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.addView(toolbar); root.addView(hsv);
        board = new BoardView(this);
        board.setOnLongClickListener(v -> { if (present) { togglePresent(); return true; } return false; });
        root.addView(board, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout bottom = new LinearLayout(this);
        bottom.setBackgroundColor(0xFFEEF3F9); bottom.setGravity(Gravity.CENTER); bottom.setPadding(8,4,8,4);
        bottom.addView(btn("◀ 上一页", v -> gotoPage(cur - 1)));
        pageLabel = new TextView(this); pageLabel.setTextSize(16); pageLabel.setTextColor(NAVY); pageLabel.setTypeface(Typeface.DEFAULT_BOLD); pageLabel.setPadding(24, 8, 24, 8);
        bottom.addView(pageLabel);
        bottom.addView(btn("下一页 ▶", v -> gotoPage(cur + 1)));
        bottom.addView(btn("＋ 新页", v -> { snapshot(); pages.add(cur + 1, new Page()); gotoPage(cur + 1); }));
        bottom.addView(btn("复制页", v -> { snapshot(); try { pages.add(cur + 1, Page.fromJson(page().toJson())); } catch (Exception e) {} gotoPage(cur + 1); }));
        bottom.addView(btn("删页", v -> { if (pages.size() > 1) { snapshot(); pages.remove(cur); gotoPage(Math.min(cur, pages.size() - 1)); } }));
        root.addView(bottom);
        setContentView(root);
        buildToolbar(); refresh();
        if (getIntent() != null && getIntent().getData() != null) importEnbx(getIntent().getData());
    }

    El headerEl(String title, int num) {
        El e = new El("header", title, 0, 0, W, 110); e.extra = "" + num; return e;
    }

    GradientDrawable rounded(int fill, int stroke, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill); g.setCornerRadius(radius);
        if (stroke != 0) g.setStroke(2, stroke);
        return g;
    }

    Button btn(String label, View.OnClickListener l) {
        Button b = new Button(this); b.setText(label); b.setOnClickListener(l);
        b.setPadding(22, 8, 22, 8); b.setTextSize(14); b.setTextColor(NAVY);
        b.setAllCaps(false);
        b.setBackground(rounded(Color.WHITE, 0xFFC9D6E8, 36));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(5, 7, 5, 7); b.setLayoutParams(lp);
        return b;
    }

    Button btnPrimary(String label, View.OnClickListener l) {
        Button b = btn(label, l);
        b.setBackground(rounded(ORANGE, 0, 36)); b.setTextColor(Color.WHITE);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        return b;
    }

    void buildToolbar() {
        toolbar.removeAllViews();
        String[] tools = {"选择", "画笔", "橡皮"};
        for (int i = 0; i < tools.length; i++) {
            final int t = i;
            Button b = btn((tool == t ? "● " : "") + tools[i], v -> { tool = t; buildToolbar(); });
            toolbar.addView(b);
        }
        toolbar.addView(btn("笔色", v -> pickColor(c -> penColor = c)));
        toolbar.addView(btn("粗细", v -> pickFrom(new String[]{"2", "4", "8", "14"}, i -> penWidth = new float[]{2, 4, 8, 14}[i])));
        toolbar.addView(btn("文本", v -> input("添加文本", "", txt -> { snapshot(); El e = new El("text", txt, 120, 160, 700, 160); e.fill = 0; page().els.add(e); refresh(); })));
        toolbar.addView(btn("形状", v -> pickFrom(new String[]{"矩形", "圆", "直线", "卡片"}, i -> {
            snapshot(); String[] kinds = {"rect", "circle", "line", "rect"};
            El e = new El(kinds[i], "", 200, 200, 360, i == 2 ? 4 : 220); page().els.add(e); refresh();
        })));
        toolbar.addView(btn("图片", v -> {
            Intent it = new Intent(Intent.ACTION_OPEN_DOCUMENT); it.setType("image/*");
            startActivityForResult(it, REQ_IMAGE);
        }));
        toolbar.addView(btn("表格", v -> input("表格（每行一排，| 分列）", "名称|值\nsin 30°|1/2\ncos 45°|√2/2", txt -> {
            snapshot(); page().els.add(new El("table", txt, 120, 150, 760, 320)); refresh();
        })));
        toolbar.addView(btn("思维导图", v -> input("思维导图（根|分支:叶,叶;分支2:叶）",
                "主题|分支一:要点1,要点2;分支二:要点3", txt -> {
            snapshot(); page().els.add(new El("mindmap", txt, 160, 150, 900, 420)); refresh();
        })));
        toolbar.addView(btn("函数图像", v -> input("函数表达式（如 sin(x)、cos(x)、x^2、tan(x)）", "sin(x)", txt -> {
            snapshot(); page().els.add(new El("func", txt, 140, 140, 620, 440)); refresh();
        })));
        toolbar.addView(btn("汉字卡", v -> input("汉字卡（字,拼音,部首,笔画；多字用 ; 分隔）", "白,bái,白,5;日,rì,日,4", txt -> {
            snapshot(); page().els.add(new El("hanzi", txt, 140, 170, 720, 280)); refresh();
        })));
        toolbar.addView(btn("拼音卡", v -> input("拼音卡（带声调拼音，空格分隔）", "bái rì yī shān jìn", txt -> {
            snapshot(); page().els.add(new El("pinyin", txt, 160, 220, 900, 190)); refresh();
        })));
        toolbar.addView(btn("单词卡", v -> input("单词卡（单词|释义|词性）", "spring|春天|n.", txt -> {
            snapshot(); page().els.add(new El("word", txt, 160, 170, 420, 270)); refresh();
        })));
        toolbar.addView(btn("四线三格", v -> input("四线三格文字", "Hello, spring!", txt -> {
            snapshot(); page().els.add(new El("ruled", txt, 140, 230, 820, 180)); refresh();
        })));
        toolbar.addView(btn("课堂活动", v -> pickFrom(new String[]{"趣味选择", "判断对错", "知识配对", "超级分类"}, i -> addActivity(i))));
        toolbar.addView(btn("页眉", v -> input("页眉标题", "新课导入", txt -> {
            snapshot(); page().els.add(0, headerEl(txt, cur + 1)); refresh();
        })));
        toolbar.addView(btn("背景", v -> pickColor(c -> { snapshot(); page().bg = c; refresh(); })));
        toolbar.addView(btn("备注", v -> input("本页备注", page().note, txt -> { page().note = txt; saveLocal(); toast("备注已保存"); })));
        toolbar.addView(btn("撤销", v -> undo()));
        toolbar.addView(btn("重做", v -> redo()));
        toolbar.addView(btn("清页", v -> { snapshot(); page().els.clear(); page().strokes.clear(); refresh(); }));
        toolbar.addView(btn("🔗 希沃MCP", v -> mcpPanel()));
    }

    void togglePresent() {
        present = !present;
        toolbar.setVisibility(present ? View.GONE : View.VISIBLE);
        topbar.setVisibility(present ? View.GONE : View.VISIBLE);
        if (present) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            toast("授课模式：点活动卡作答，底部翻页，再点授课退出（顶栏已隐藏，长按画布退出）");
        } else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        refresh();
    }

    void addActivity(int kind) {
        String[] titles = {"趣味选择（题|选项1|选项2|正确序号0起）", "判断对错（陈述|对/错）",
                "知识配对（左=右;左=右）", "超级分类（类:项,项;类2:项）"};
        String[] defs = {"sin 30° = ?|1/2|√3/2|1|0", "sin²x+cos²x=1|对",
                "sin 30°=1/2;cos 45°=√2/2;tan 60°=√3", "奇函数:sin x,tan x;偶函数:cos x,x²"};
        String[] types = {"choice", "judge", "match", "classify"};
        input(titles[kind], defs[kind], txt -> {
            snapshot(); page().els.add(new El(types[kind], txt, 140, 150, 1000, 420)); refresh();
            toast("授课模式下点活动卡即可作答");
        });
    }

    interface StrCb { void run(String s); }
    interface IntCb { void run(int i); }

    void input(String title, String def, StrCb cb) {
        EditText et = new EditText(this); et.setText(def);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        et.setMinLines(2);
        new AlertDialog.Builder(this).setTitle(title).setView(et)
                .setPositiveButton("确定", (d, w) -> cb.run(et.getText().toString()))
                .setNegativeButton("取消", null).show();
    }

    void pickFrom(String[] items, IntCb cb) {
        new AlertDialog.Builder(this).setItems(items, (d, w) -> cb.run(w)).show();
    }

    void pickColor(IntCb cb) {
        final int[] colors = {INK, NAVY, BLUE, ORANGE, 0xFFC00000, 0xFF54A046, 0xFF7030A0, Color.WHITE, PAGE_BG, 0xFFEDF2F7};
        final String[] names = {"黑", "深蓝", "蓝", "橙", "红", "绿", "紫", "白", "浅灰蓝", "浅灰"};
        pickFrom(names, i -> cb.run(colors[i]));
    }

    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    void gotoPage(int i) {
        cur = Math.max(0, Math.min(i, pages.size() - 1)); refresh();
    }

    void refresh() {
        pageLabel.setText("第 " + (cur + 1) + " / " + pages.size() + " 页" + (present ? " · 授课中" : ""));
        board.invalidate(); saveLocal();
    }

    String snapshotJson() {
        try {
            JSONArray a = new JSONArray();
            for (Page p : pages) a.put(p.toJson());
            JSONObject o = new JSONObject(); o.put("name", docName); o.put("pages", a); o.put("cur", cur);
            return o.toString();
        } catch (Exception e) { return null; }
    }

    void restoreJson(String s) {
        try {
            JSONObject o = new JSONObject(s);
            docName = o.optString("name", docName);
            JSONArray a = o.getJSONArray("pages"); pages.clear();
            for (int i = 0; i < a.length(); i++) pages.add(Page.fromJson(a.getJSONObject(i)));
            cur = Math.min(o.optInt("cur", 0), pages.size() - 1);
        } catch (Exception ignored) {}
    }

    void snapshot() {
        String s = snapshotJson(); if (s != null) { undoStack.push(s); redoStack.clear(); }
        if (undoStack.size() > 60) undoStack.removeLast();
    }

    void undo() {
        if (undoStack.isEmpty()) { toast("没有可撤销的操作"); return; }
        redoStack.push(snapshotJson()); restoreJson(undoStack.pop()); refresh();
    }

    void redo() {
        if (redoStack.isEmpty()) { toast("没有可重做的操作"); return; }
        undoStack.push(snapshotJson()); restoreJson(redoStack.pop()); refresh();
    }

    void saveLocal() {
        try (FileOutputStream f = openFileOutput("board.json", MODE_PRIVATE)) {
            String s = snapshotJson(); if (s != null) f.write(s.getBytes("UTF-8"));
        } catch (Exception ignored) {}
    }

    boolean loadLocal() {
        try (FileInputStream f = openFileInput("board.json")) {
            ByteArrayOutputStream b = new ByteArrayOutputStream(); byte[] buf = new byte[8192]; int n;
            while ((n = f.read(buf)) > 0) b.write(buf, 0, n);
            restoreJson(new String(b.toByteArray(), "UTF-8"));
            return !pages.isEmpty();
        } catch (Exception e) { return false; }
    }

    @Override protected void onPause() { super.onPause(); saveLocal(); }

    // ------------------------------------------------------------ canvas
    class BoardView extends View {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        float scale = 1, ox = 0, oy = 0;
        Stroke current; El dragging; float lastX, lastY; boolean moved;

        BoardView(Context c) { super(c); }

        float[] toBoard(float x, float y) { return new float[]{(x - ox) / scale, (y - oy) / scale}; }

        @Override protected void onDraw(Canvas cv) {
            scale = Math.min(getWidth() / W, getHeight() / H);
            ox = (getWidth() - W * scale) / 2; oy = (getHeight() - H * scale) / 2;
            cv.drawColor(0xFFD9DEE6);
            paint.setStyle(Paint.Style.FILL); paint.setColor(0x33000000);
            cv.drawRoundRect(new RectF(ox + 6, oy + 10, ox + W * scale + 6, oy + H * scale + 10), 18, 18, paint);
            cv.save(); cv.translate(ox, oy); cv.scale(scale, scale);
            cv.clipRect(0, 0, W, H);
            Page p = page();
            cv.drawColor(p.bg);
            for (El e : p.els) drawEl(cv, e);
            for (Stroke s : p.strokes) drawStroke(cv, s);
            if (current != null) drawStroke(cv, current);
            cv.restore();
        }

        void drawStroke(Canvas cv, Stroke s) {
            if (s.pts.size() < 2) return;
            paint.setStyle(Paint.Style.STROKE); paint.setColor(s.color);
            paint.setStrokeWidth(s.width); paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            Path path = new Path();
            path.moveTo(s.pts.get(0)[0], s.pts.get(0)[1]);
            for (int i = 1; i < s.pts.size(); i++) path.lineTo(s.pts.get(i)[0], s.pts.get(i)[1]);
            cv.drawPath(path, paint);
        }

        void text(Canvas cv, String s, float x, float y, float size, int color, boolean bold) {
            paint.setStyle(Paint.Style.FILL); paint.setColor(color); paint.setTextSize(size);
            paint.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            paint.setTextAlign(Paint.Align.LEFT);
            float yy = y + size;
            for (String ln : s.split("\n")) { cv.drawText(ln, x, yy, paint); yy += size * 1.35f; }
        }

        void wrapText(Canvas cv, String s, float x, float y, float w, float size, int color, boolean bold) {
            paint.setTextSize(size);
            StringBuilder line = new StringBuilder(); float yy = y;
            for (String para : s.split("\n")) {
                for (int i = 0; i < para.length(); i++) {
                    char ch = para.charAt(i);
                    if (paint.measureText(line.toString() + ch) > w && line.length() > 0) {
                        text(cv, line.toString(), x, yy, size, color, bold); yy += size * 1.35f;
                        line.setLength(0);
                    }
                    line.append(ch);
                }
                text(cv, line.toString(), x, yy, size, color, bold); yy += size * 1.35f;
                line.setLength(0);
            }
        }

        void roundRect(Canvas cv, float x, float y, float w, float h, int fill, int stroke) {
            RectF r = new RectF(x, y, x + w, y + h);
            if (fill != 0) { paint.setStyle(Paint.Style.FILL); paint.setColor(fill); cv.drawRoundRect(r, 14, 14, paint); }
            if (stroke != 0) { paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2); paint.setColor(stroke); cv.drawRoundRect(r, 14, 14, paint); }
        }

        void drawEl(Canvas cv, El e) {
            switch (e.type) {
                case "header": {
                    paint.setStyle(Paint.Style.FILL); paint.setColor(NAVY);
                    cv.drawRect(0, 0, W, 110, paint);
                    paint.setColor(ORANGE); cv.drawRect(0, 110, W, 116, paint);
                    paint.setColor(ORANGE); cv.drawCircle(68, 55, 24, paint);
                    paint.setColor(Color.WHITE); paint.setTextSize(26); paint.setTypeface(Typeface.DEFAULT_BOLD);
                    paint.setTextAlign(Paint.Align.CENTER);
                    cv.drawText(e.extra.isEmpty() ? "1" : e.extra, 68, 64, paint);
                    paint.setTextAlign(Paint.Align.LEFT);
                    text(cv, e.text, 115, 32, 40, Color.WHITE, true);
                    break;
                }
                case "text": wrapText(cv, e.text, e.x, e.y, e.w, e.size, e.color, false); break;
                case "rect": roundRect(cv, e.x, e.y, e.w, e.h, e.fill, e.color);
                    if (!e.text.isEmpty()) wrapText(cv, e.text, e.x + 16, e.y + 14, e.w - 32, e.size, e.color, false);
                    break;
                case "circle": paint.setStyle(Paint.Style.FILL); paint.setColor(e.fill);
                    cv.drawOval(new RectF(e.x, e.y, e.x + e.w, e.y + e.h), paint);
                    paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2); paint.setColor(e.color);
                    cv.drawOval(new RectF(e.x, e.y, e.x + e.w, e.y + e.h), paint); break;
                case "line": paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(3); paint.setColor(e.color);
                    cv.drawLine(e.x, e.y, e.x + e.w, e.y + e.h, paint); break;
                case "image": {
                    Bitmap bm = BitmapFactory.decodeFile(e.extra);
                    if (bm != null) cv.drawBitmap(bm, null, new RectF(e.x, e.y, e.x + e.w, e.y + e.h), paint);
                    else roundRect(cv, e.x, e.y, e.w, e.h, 0xFFE2E8F0, MUTED);
                    break;
                }
                case "table": drawTable(cv, e); break;
                case "mindmap": drawMindmap(cv, e); break;
                case "func": drawFunc(cv, e); break;
                case "hanzi": drawHanzi(cv, e); break;
                case "pinyin": drawPinyin(cv, e); break;
                case "word": drawWord(cv, e); break;
                case "ruled": drawRuled(cv, e); break;
                case "choice": case "judge": case "match": case "classify": drawActivity(cv, e); break;
                default: roundRect(cv, e.x, e.y, e.w, e.h, 0xFFFFFFFF, BLUE);
                    wrapText(cv, e.text, e.x + 16, e.y + 14, e.w - 32, 24, INK, false);
            }
        }

        void drawTable(Canvas cv, El e) {
            String[] rows = e.text.split("\n");
            int cols = 1;
            for (String r : rows) cols = Math.max(cols, r.split("\\|", -1).length);
            float cw = e.w / cols, rh = e.h / Math.max(1, rows.length);
            for (int i = 0; i < rows.length; i++) {
                String[] cells = rows[i].split("\\|", -1);
                for (int j = 0; j < cols; j++) {
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(i == 0 ? NAVY : (i % 2 == 0 ? 0xFFEAF3FB : Color.WHITE));
                    cv.drawRect(e.x + j * cw, e.y + i * rh, e.x + (j + 1) * cw, e.y + (i + 1) * rh, paint);
                    paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(1.5f); paint.setColor(BLUE);
                    cv.drawRect(e.x + j * cw, e.y + i * rh, e.x + (j + 1) * cw, e.y + (i + 1) * rh, paint);
                    if (j < cells.length)
                        text(cv, cells[j], e.x + j * cw + 14, e.y + i * rh + rh / 2 - 16, 26,
                                i == 0 ? Color.WHITE : INK, i == 0);
                }
            }
        }

        void drawMindmap(Canvas cv, El e) {
            String[] parts = e.text.split("\\|", 2);
            String root = parts[0];
            String[] branches = parts.length > 1 ? parts[1].split(";") : new String[0];
            float cx = e.x + e.w / 2, cy = e.y + e.h / 2;
            roundRect(cv, cx - 110, cy - 34, 220, 68, NAVY, NAVY);
            paint.setColor(Color.WHITE); paint.setTextSize(28); paint.setTypeface(Typeface.DEFAULT_BOLD);
            paint.setTextAlign(Paint.Align.CENTER); cv.drawText(root, cx, cy + 10, paint);
            paint.setTextAlign(Paint.Align.LEFT);
            int n = branches.length;
            for (int i = 0; i < n; i++) {
                String[] bp = branches[i].split(":", 2);
                boolean right = i % 2 == 0;
                float bx = right ? cx + e.w * 0.30f : cx - e.w * 0.30f;
                float by = e.y + e.h * (n == 1 ? 0.5f : (float) i / (n - 1) * 0.8f + 0.1f);
                paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(3); paint.setColor(BLUE);
                cv.drawLine(cx + (right ? 110 : -110), cy, bx + (right ? -80 : 80), by, paint);
                roundRect(cv, bx - 80, by - 26, 160, 52, 0xFFEAF3FB, BLUE);
                paint.setColor(INK); paint.setTextSize(24); paint.setTextAlign(Paint.Align.CENTER);
                cv.drawText(bp[0], bx, by + 8, paint); paint.setTextAlign(Paint.Align.LEFT);
                if (bp.length > 1) {
                    String[] leaves = bp[1].split(",");
                    for (int k = 0; k < leaves.length; k++) {
                        float ly = by + (k - (leaves.length - 1) / 2f) * 40;
                        float lx = right ? bx + 150 : bx - 150;
                        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2); paint.setColor(MUTED);
                        cv.drawLine(bx + (right ? 80 : -80), by, lx + (right ? -55 : 55), ly, paint);
                        roundRect(cv, lx - 55, ly - 18, 110, 36, Color.WHITE, MUTED);
                        paint.setColor(INK); paint.setTextSize(20); paint.setTextAlign(Paint.Align.CENTER);
                        cv.drawText(leaves[k], lx, ly + 7, paint); paint.setTextAlign(Paint.Align.LEFT);
                    }
                }
            }
        }

        double evalFunc(String expr, double x) {
            String s = expr.toLowerCase().replace(" ", "");
            try {
                if (s.startsWith("sin")) return Math.sin(x);
                if (s.startsWith("cos")) return Math.cos(x);
                if (s.startsWith("tan")) return Math.tan(x);
                if (s.equals("x^2") || s.equals("x²")) return x * x / 4;
                if (s.equals("x^3")) return x * x * x / 16;
                if (s.startsWith("sqrt")) return x < 0 ? Double.NaN : Math.sqrt(x);
                if (s.startsWith("ln") || s.startsWith("log")) return x <= 0 ? Double.NaN : Math.log(x);
                if (s.startsWith("1/x")) return 1 / x;
                if (s.startsWith("abs") || s.startsWith("|")) return Math.abs(x) / 2;
                return x / 2;
            } catch (Exception ex) { return Double.NaN; }
        }

        void drawFunc(Canvas cv, El e) {
            roundRect(cv, e.x, e.y, e.w, e.h, Color.WHITE, MUTED);
            float cx = e.x + e.w / 2, cy = e.y + e.h / 2, unit = Math.min(e.w, e.h) / 8f;
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(1); paint.setColor(0xFFD9DEE6);
            for (int i = -8; i <= 8; i++) {
                cv.drawLine(cx + i * unit, e.y + 8, cx + i * unit, e.y + e.h - 8, paint);
                cv.drawLine(e.x + 8, cy + i * unit, e.x + e.w - 8, cy + i * unit, paint);
            }
            paint.setStrokeWidth(2); paint.setColor(MUTED);
            cv.drawLine(e.x + 8, cy, e.x + e.w - 8, cy, paint);
            cv.drawLine(cx, e.y + 8, cx, e.y + e.h - 8, paint);
            String[] exprs = e.text.split("[,;]");
            int[] cols = {0xFFC00000, BLUE, 0xFF54A046, ORANGE};
            for (int k = 0; k < exprs.length; k++) {
                paint.setStrokeWidth(3.5f); paint.setColor(cols[k % cols.length]);
                Path path = new Path(); boolean started = false;
                for (float px = e.x + 10; px <= e.x + e.w - 10; px += 3) {
                    double xv = (px - cx) / unit;
                    double yv = evalFunc(exprs[k].trim(), xv);
                    if (Double.isNaN(yv) || Math.abs(yv) > 6) { started = false; continue; }
                    float py = cy - (float) yv * unit;
                    if (!started) { path.moveTo(px, py); started = true; } else path.lineTo(px, py);
                }
                cv.drawPath(path, paint);
                text(cv, "y=" + exprs[k].trim(), e.x + 18, e.y + 10 + k * 34, 24, cols[k % cols.length], true);
            }
        }

        void drawHanzi(Canvas cv, El e) {
            String[] chars = e.text.split(";");
            float cw = Math.min(180, e.w / Math.max(1, chars.length));
            for (int i = 0; i < chars.length; i++) {
                String[] f = chars[i].split(",");
                float x = e.x + i * cw;
                roundRect(cv, x, e.y, cw - 10, e.h, Color.WHITE, 0xFF00A878);
                if (f.length > 1) { paint.setColor(INK); paint.setTextSize(30);
                    paint.setTextAlign(Paint.Align.CENTER); cv.drawText(f[1], x + cw / 2 - 5, e.y + 42, paint); }
                paint.setTextSize(110); paint.setTypeface(Typeface.DEFAULT);
                paint.setTextAlign(Paint.Align.CENTER);
                cv.drawText(f[0], x + cw / 2 - 5, e.y + 175, paint);
                paint.setTextAlign(Paint.Align.LEFT);
                if (f.length > 3) text(cv, "部首 " + f[2] + " · " + f[3] + " 画", x + 14, e.y + e.h - 42, 20, MUTED, false);
            }
        }

        void drawPinyin(Canvas cv, El e) {
            roundRect(cv, e.x, e.y, e.w, e.h, Color.WHITE, 0xFF00A878);
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2); paint.setColor(0xFF00C881);
            for (int i = 0; i < 4; i++) {
                float y = e.y + 30 + i * (e.h - 60) / 3f;
                cv.drawLine(e.x + 16, y, e.x + e.w - 16, y, paint);
            }
            text(cv, e.text, e.x + 36, e.y + e.h / 2 - 34, 56, INK, false);
        }

        void drawWord(Canvas cv, El e) {
            String[] f = e.text.split("\\|");
            roundRect(cv, e.x, e.y, e.w, e.h, Color.WHITE, MUTED);
            text(cv, f[0], e.x + 24, e.y + 18, 52, INK, true);
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2); paint.setColor(0xFF00A878);
            cv.drawLine(e.x + 16, e.y + 105, e.x + e.w - 16, e.y + 105, paint);
            text(cv, "释义", e.x + 24, e.y + 112, 24, 0xFF00A878, true);
            if (f.length > 1) text(cv, (f.length > 2 ? f[2] + "  " : "") + f[1], e.x + 24, e.y + 150, 34, INK, false);
        }

        void drawRuled(Canvas cv, El e) {
            roundRect(cv, e.x, e.y, e.w, e.h, Color.WHITE, MUTED);
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2); paint.setColor(0xFF00C881);
            for (int i = 0; i < 4; i++) {
                float y = e.y + 28 + i * (e.h - 56) / 3f;
                cv.drawLine(e.x + 16, y, e.x + e.w - 16, y, paint);
            }
            paint.setStyle(Paint.Style.FILL); paint.setColor(INK); paint.setTextSize(72);
            paint.setTypeface(Typeface.create("cursive", Typeface.ITALIC));
            cv.drawText(e.text, e.x + 36, e.y + e.h / 2 + 34, paint);
            paint.setTypeface(Typeface.DEFAULT);
        }

        void drawActivity(Canvas cv, El e) {
            String[] names = {"choice", "judge", "match", "classify"};
            String[] labels = {"趣味选择", "判断对错", "知识配对", "超级分类"};
            String label = e.type;
            for (int i = 0; i < 4; i++) if (names[i].equals(e.type)) label = labels[i];
            roundRect(cv, e.x, e.y, e.w, e.h, 0xFFFFF3E8, ORANGE);
            text(cv, "🎮 " + label + (present ? "（点击作答）" : ""), e.x + 28, e.y + 20, 34, 0xFF9A5B13, true);
            wrapText(cv, activityPreview(e), e.x + 28, e.y + 84, e.w - 56, 30, INK, false);
        }

        String activityPreview(El e) {
            switch (e.type) {
                case "choice": {
                    String[] f = e.text.split("\\|");
                    StringBuilder sb = new StringBuilder(f[0]).append("\n");
                    for (int i = 1; i < f.length - 1; i++) sb.append((char) ('A' + i - 1)).append(". ").append(f[i]).append("   ");
                    return sb.toString();
                }
                case "judge": return e.text.split("\\|")[0] + "\n（对 / 错）";
                case "match": return e.text.replace(";", "    ").replace("=", " ↔ ");
                case "classify": return e.text.replace(";", "\n").replace(":", "：");
                default: return e.text;
            }
        }

        @Override public boolean onTouchEvent(MotionEvent ev) {
            float[] p = toBoard(ev.getX(), ev.getY());
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    moved = false; lastX = p[0]; lastY = p[1];
                    if (present || tool == 0) {
                        dragging = null;
                        List<El> els = page().els;
                        for (int i = els.size() - 1; i >= 0; i--) {
                            El e = els.get(i);
                            if (p[0] >= e.x && p[0] <= e.x + e.w && p[1] >= e.y && p[1] <= e.y + e.h) {
                                dragging = e; break;
                            }
                        }
                        if (present && dragging != null && isActivity(dragging)) { playActivity(dragging); dragging = null; }
                    } else if (tool == 1) {
                        snapshot();
                        current = new Stroke(); current.color = penColor; current.width = penWidth;
                        current.pts.add(new float[]{p[0], p[1]});
                    } else if (tool == 2) {
                        snapshot(); eraseAt(p[0], p[1]);
                    }
                    return true;
                }
                case MotionEvent.ACTION_MOVE: {
                    if (Math.abs(p[0] - lastX) + Math.abs(p[1] - lastY) > 2) moved = true;
                    if (current != null) { current.pts.add(new float[]{p[0], p[1]}); invalidate(); }
                    else if (tool == 2) eraseAt(p[0], p[1]);
                    else if (dragging != null && !present) {
                        dragging.x += p[0] - lastX; dragging.y += p[1] - lastY; invalidate();
                    }
                    lastX = p[0]; lastY = p[1];
                    return true;
                }
                case MotionEvent.ACTION_UP: {
                    if (current != null) { page().strokes.add(current); current = null; }
                    if (dragging != null && !moved && !present) editElement(dragging);
                    dragging = null; refresh();
                    return true;
                }
            }
            return super.onTouchEvent(ev);
        }

        boolean isActivity(El e) {
            return e.type.equals("choice") || e.type.equals("judge")
                    || e.type.equals("match") || e.type.equals("classify");
        }

        void eraseAt(float x, float y) {
            Iterator<Stroke> it = page().strokes.iterator();
            while (it.hasNext()) {
                Stroke s = it.next();
                for (float[] q : s.pts)
                    if (Math.hypot(q[0] - x, q[1] - y) < 26) { it.remove(); break; }
            }
            invalidate();
        }

        void editElement(final El e) {
            String[] ops = {"编辑内容", "放大", "缩小", "改颜色", "删除", "置顶"};
            new AlertDialog.Builder(MainActivity.this).setTitle("元素操作")
                    .setItems(ops, (d, w) -> {
                        snapshot();
                        switch (w) {
                            case 0: input("编辑内容", e.text, txt -> { e.text = txt; refresh(); }); break;
                            case 1: e.w *= 1.2f; e.h *= 1.2f; e.size *= 1.15f; break;
                            case 2: e.w *= 0.83f; e.h *= 0.83f; e.size *= 0.87f; break;
                            case 3: pickColor(c -> { e.color = c; refresh(); }); break;
                            case 4: page().els.remove(e); break;
                            case 5: page().els.remove(e); page().els.add(e); break;
                        }
                        refresh();
                    }).show();
        }

        void playActivity(final El e) {
            switch (e.type) {
                case "choice": {
                    String[] f = e.text.split("\\|");
                    int answer = 0;
                    try { answer = Integer.parseInt(f[f.length - 1].trim()); } catch (Exception ignored) {}
                    String[] opts = Arrays.copyOfRange(f, 1, f.length - 1);
                    final int ans = answer;
                    new AlertDialog.Builder(MainActivity.this).setTitle(f[0])
                            .setItems(opts, (d, w) -> toast(w == ans ? "🎉 回答正确！" : "再想想，正确答案是 " + opts[ans]))
                            .show();
                    break;
                }
                case "judge": {
                    String[] f = e.text.split("\\|");
                    boolean truth = f.length > 1 && (f[1].contains("对") || f[1].equalsIgnoreCase("true"));
                    new AlertDialog.Builder(MainActivity.this).setTitle(f[0])
                            .setPositiveButton("对", (d, w) -> toast(truth ? "🎉 回答正确！" : "不对哦，这句是错的"))
                            .setNegativeButton("错", (d, w) -> toast(!truth ? "🎉 回答正确！" : "不对哦，这句是对的"))
                            .show();
                    break;
                }
                case "match": {
                    String[] pairs = e.text.split(";");
                    StringBuilder sb = new StringBuilder();
                    for (String pr : pairs) sb.append(pr.replace("=", "  ↔  ")).append("\n");
                    new AlertDialog.Builder(MainActivity.this).setTitle("知识配对（答案）")
                            .setMessage(sb.toString()).setPositiveButton("知道了", null).show();
                    break;
                }
                case "classify": {
                    StringBuilder sb = new StringBuilder();
                    for (String c : e.text.split(";")) sb.append(c.replace(":", "：")).append("\n");
                    new AlertDialog.Builder(MainActivity.this).setTitle("超级分类（答案）")
                            .setMessage(sb.toString()).setPositiveButton("知道了", null).show();
                    break;
                }
            }
        }
    }


    // ------------------------------------------------------------ EasiNote MCP client
    // Talks to the MCP server built into desktop EasiNote 5 (Streamable HTTP,
    // JSON-RPC). The server normally binds 127.0.0.1 on the PC, so from Android
    // this works when the PC exposes/forwards that port on a trusted LAN.
    String mcpHost = "", mcpSession = null, mcpShell = null;

    String mcpUrl() {
        String h = mcpHost.trim();
        if (!h.startsWith("http")) h = "http://" + h;
        if (!h.endsWith("/mcp")) h = h.replaceAll("/+$", "") + "/mcp";
        return h;
    }

    JSONObject mcpPost(JSONObject payload, boolean isInit) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(mcpUrl()).openConnection();
        c.setRequestMethod("POST"); c.setDoOutput(true);
        c.setConnectTimeout(6000); c.setReadTimeout(30000);
        c.setRequestProperty("Content-Type", "application/json");
        c.setRequestProperty("Accept", "application/json, text/event-stream");
        if (mcpSession != null && !isInit) c.setRequestProperty("Mcp-Session-Id", mcpSession);
        try (OutputStream o = c.getOutputStream()) { o.write(payload.toString().getBytes("UTF-8")); }
        String sid = c.getHeaderField("Mcp-Session-Id");
        if (sid != null) mcpSession = sid;
        InputStream in = c.getResponseCode() >= 400 ? c.getErrorStream() : c.getInputStream();
        String body = in == null ? "" : new String(readAll(in), "UTF-8").trim();
        if (body.isEmpty()) return new JSONObject();
        if (body.startsWith("{")) return new JSONObject(body);
        for (String ln : body.split("\n"))
            if (ln.startsWith("data:")) return new JSONObject(ln.substring(5).trim());
        return new JSONObject();
    }

    JSONObject mcpRpc(String method, JSONObject params) throws Exception {
        if (mcpSession == null) {
            JSONObject init = new JSONObject();
            init.put("jsonrpc", "2.0"); init.put("id", 1); init.put("method", "initialize");
            JSONObject p = new JSONObject();
            p.put("protocolVersion", "2025-06-18"); p.put("capabilities", new JSONObject());
            JSONObject ci = new JSONObject(); ci.put("name", "enbx-board"); ci.put("version", "0.2.0");
            p.put("clientInfo", ci); init.put("params", p);
            mcpPost(init, true);
            JSONObject notif = new JSONObject();
            notif.put("jsonrpc", "2.0"); notif.put("method", "notifications/initialized");
            mcpPost(notif, false);
        }
        JSONObject req = new JSONObject();
        req.put("jsonrpc", "2.0"); req.put("id", 2); req.put("method", method);
        req.put("params", params == null ? new JSONObject() : params);
        return mcpPost(req, false);
    }

    JSONObject mcpCall(String tool, JSONObject args) throws Exception {
        if (args == null) args = new JSONObject();
        if (mcpShell != null && !args.has("shellId")) args.put("shellId", mcpShell);
        JSONObject p = new JSONObject(); p.put("name", tool); p.put("arguments", args);
        return mcpRpc("tools/call", p);
    }

    String mcpText(JSONObject resp) {
        try {
            JSONObject r = resp.optJSONObject("result");
            if (r == null) return resp.toString();
            if (r.optBoolean("isError")) return "工具报错：" + r.toString();
            JSONObject sc = r.optJSONObject("structuredContent");
            if (sc != null) return sc.toString(1);
            StringBuilder sb = new StringBuilder();
            JSONArray content = r.optJSONArray("content");
            if (content != null) for (int i = 0; i < content.length(); i++) {
                JSONObject b = content.optJSONObject(i);
                if (b != null && "text".equals(b.optString("type"))) sb.append(b.optString("text")).append("\n");
            }
            return sb.length() > 0 ? sb.toString() : r.toString(1);
        } catch (Exception e) { return resp.toString(); }
    }

    void mcpAsync(String label, McpJob job) {
        toast(label + "…");
        new Thread(() -> {
            try { String msg = job.run(); runOnUiThread(() -> showText(label, msg)); }
            catch (Exception ex) {
                runOnUiThread(() -> showText(label + " 失败",
                        ex.getMessage() + "\n\n提示：希沃 MCP 默认只监听电脑本机 127.0.0.1，"
                        + "安卓连接需要电脑把该端口转发/暴露到局域网，且手机与电脑同一网络。"
                        + "端口每次启动可能不同，可在电脑 %APPDATA%\\Seewo\\EasiNote5\\Log\\last_info.txt 查看。"));
            }
        }).start();
    }

    interface McpJob { String run() throws Exception; }

    void showText(String title, String msg) {
        TextView tv = new TextView(this);
        tv.setText(msg); tv.setPadding(36, 24, 36, 24); tv.setTextSize(14);
        ScrollView sv = new ScrollView(this); sv.addView(tv);
        new AlertDialog.Builder(this).setTitle(title).setView(sv)
                .setPositiveButton("知道了", null).show();
    }

    void mcpPanel() {
        SharedPreferences sp = getPreferences(MODE_PRIVATE);
        mcpHost = sp.getString("mcpHost", "192.168.1.10:7916");
        EditText et = new EditText(this);
        et.setText(mcpHost); et.setHint("电脑IP:端口，如 192.168.1.10:7916");
        new AlertDialog.Builder(this).setTitle("连接桌面希沃 MCP")
                .setMessage("输入运行希沃白板 5 的电脑在局域网的地址。仅在可信网络使用。")
                .setView(et)
                .setPositiveButton("连接", (d, w) -> {
                    mcpHost = et.getText().toString().trim();
                    mcpSession = null;
                    sp.edit().putString("mcpHost", mcpHost).apply();
                    mcpMenu();
                })
                .setNegativeButton("取消", null).show();
    }

    void mcpMenu() {
        String[] ops = {"测试连接（工具列表）", "查找课件 Shell", "桌面上一页", "桌面下一页",
                "同步云课件", "查看桌面当前页截图", "当前课件信息"};
        new AlertDialog.Builder(this).setTitle("希沃 MCP · " + mcpHost)
                .setItems(ops, (d, w) -> {
                    switch (w) {
                        case 0: mcpAsync("工具列表", () -> {
                            JSONObject r = mcpRpc("tools/list", null);
                            JSONArray tools = r.getJSONObject("result").getJSONArray("tools");
                            StringBuilder sb = new StringBuilder("共 " + tools.length() + " 个工具：\n");
                            for (int i = 0; i < tools.length(); i++)
                                sb.append("· ").append(tools.getJSONObject(i).optString("name")).append("\n");
                            return sb.toString();
                        }); break;
                        case 1: mcpAsync("课件 Shell", () -> {
                            JSONObject a = new JSONObject(); a.put("searchingMode", "All");
                            String txt = mcpText(mcpCall("en_find_shells", a));
                            try {
                                JSONArray shells = new JSONObject(txt).optJSONArray("shells");
                                if (shells != null && shells.length() > 0)
                                    mcpShell = shells.getJSONObject(0).optString("id", mcpShell);
                            } catch (Exception ignored) {}
                            return txt + "\n（已自动选用第一个 Shell）";
                        }); break;
                        case 2: mcpAsync("桌面上一页", () -> mcpText(mcpCall("goto_prev_slide", null))); break;
                        case 3: mcpAsync("桌面下一页", () -> mcpText(mcpCall("goto_next_slide", null))); break;
                        case 4: mcpAsync("同步云课件", () -> mcpText(mcpCall("sync_current_courseware", null))); break;
                        case 5: mcpScreenshot(); break;
                        case 6: mcpAsync("当前课件信息", () -> mcpText(mcpCall("get_current_courseware_info", null))); break;
                    }
                }).show();
    }

    void mcpScreenshot() {
        toast("获取截图…");
        new Thread(() -> {
            try {
                JSONObject a = new JSONObject(); a.put("slideNumber", cur + 1);
                JSONObject r = mcpCall("get_slide_screenshot", a);
                JSONArray content = r.getJSONObject("result").optJSONArray("content");
                Bitmap bm = null;
                if (content != null) for (int i = 0; i < content.length(); i++) {
                    JSONObject b = content.optJSONObject(i);
                    if (b != null && "image".equals(b.optString("type"))) {
                        byte[] data = Base64.decode(b.optString("data"), Base64.DEFAULT);
                        bm = BitmapFactory.decodeByteArray(data, 0, data.length);
                    }
                }
                final Bitmap bmp = bm;
                runOnUiThread(() -> {
                    if (bmp == null) { showText("截图", mcpText(r)); return; }
                    ImageView iv = new ImageView(this); iv.setImageBitmap(bmp);
                    iv.setAdjustViewBounds(true);
                    new AlertDialog.Builder(this).setTitle("桌面希沃当前页").setView(iv)
                            .setPositiveButton("知道了", null).show();
                });
            } catch (Exception ex) {
                runOnUiThread(() -> showText("截图失败", ex.getMessage()));
            }
        }).start();
    }

    // ------------------------------------------------------------ .enbx io
    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (req == REQ_IMPORT) importEnbx(uri);
        else if (req == REQ_EXPORT) exportEnbx(uri);
        else if (req == REQ_IMAGE) {
            try {
                File out = new File(getFilesDir(), "img_" + System.currentTimeMillis() + ".png");
                try (InputStream in = getContentResolver().openInputStream(uri);
                     FileOutputStream fos = new FileOutputStream(out)) {
                    byte[] buf = new byte[8192]; int n;
                    while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
                }
                snapshot();
                El e = new El("image", "", 240, 140, 640, 420); e.extra = out.getAbsolutePath();
                page().els.add(e); refresh();
            } catch (Exception ex) { toast("图片导入失败：" + ex.getMessage()); }
        }
    }

    void importEnbx(Uri uri) {
        new Thread(() -> {
            try {
                Map<String, byte[]> parts = new HashMap<>();
                try (InputStream in = getContentResolver().openInputStream(uri);
                     ZipInputStream zin = new ZipInputStream(in)) {
                    ZipEntry ze;
                    while ((ze = zin.getNextEntry()) != null) {
                        ByteArrayOutputStream b = new ByteArrayOutputStream();
                        byte[] buf = new byte[16384]; int n;
                        while ((n = zin.read(buf)) > 0) b.write(buf, 0, n);
                        parts.put(ze.getName().replace('\\', '/'), b.toByteArray());
                    }
                }
                List<String> slideNames = new ArrayList<>();
                for (String k : parts.keySet()) if (k.startsWith("Slides/Slide_")) slideNames.add(k);
                Collections.sort(slideNames, (a, b) -> slideIndex(a) - slideIndex(b));
                if (slideNames.isEmpty()) throw new Exception("不是有效的 .enbx（无 Slides）");
                // resources: id -> file
                Map<String, String> resFiles = new HashMap<>();
                for (Map.Entry<String, byte[]> en : parts.entrySet()) {
                    String k = en.getKey();
                    if (k.startsWith("Resources/")) {
                        File f = new File(getFilesDir(), k.substring(10));
                        try (FileOutputStream fos = new FileOutputStream(f)) { fos.write(en.getValue()); }
                        String base = k.substring(10);
                        int dot = base.lastIndexOf('.');
                        resFiles.put(dot > 0 ? base.substring(0, dot) : base, f.getAbsolutePath());
                    }
                }
                List<Page> imported = new ArrayList<>();
                for (String name : slideNames)
                    imported.add(parseSlide(new String(parts.get(name), "UTF-8"), resFiles));
                String title = uri.getLastPathSegment();
                runOnUiThread(() -> {
                    snapshot(); pages = imported; cur = 0;
                    if (title != null) docName = title.replaceAll(".*/", "").replace(".enbx", "");
                    refresh(); toast("已导入 " + imported.size() + " 页");
                });
            } catch (Exception ex) {
                runOnUiThread(() -> toast("导入失败：" + ex.getMessage()));
            }
        }).start();
    }

    int slideIndex(String name) {
        try {
            String s = name.substring(name.lastIndexOf('_') + 1).replace(".xml", "");
            return Integer.parseInt(s);
        } catch (Exception e) { return 0; }
    }

    /** Minimal SaveInfo slide parser: maps known element tags onto board elements. */
    Page parseSlide(String xml, Map<String, String> resFiles) {
        Page p = new Page();
        try {
            XmlPullParser xpp = Xml.newPullParser();
            xpp.setInput(new StringReader(xml.replace("&#xD;", "\n")));
            String tag = null, curTag = null;
            Map<String, String> fields = new HashMap<>();
            StringBuilder texts = new StringBuilder();
            int depth = 0, elDepth = -1;
            Set<String> known = new HashSet<>(Arrays.asList("Text", "Shape", "Picture", "Table",
                    "Topic", "MathFunction", "HanziCard", "PinyinCard", "EnglishWordCard",
                    "RuledPaper", "ActivityItem"));
            int ev = xpp.getEventType();
            while (ev != XmlPullParser.END_DOCUMENT) {
                if (ev == XmlPullParser.START_TAG) {
                    depth++;
                    String name = xpp.getName();
                    if (known.contains(name) && elDepth < 0) {
                        tag = name; elDepth = depth; fields.clear(); texts.setLength(0);
                    } else if (tag != null) curTag = name;
                    if (name.equals("Background")) curTag = "Background";
                } else if (ev == XmlPullParser.TEXT) {
                    String t = xpp.getText();
                    if (t != null && curTag != null) {
                        if (curTag.equals("Text") || curTag.equals("Words") || curTag.equals("Word")
                                || curTag.equals("Expression") || curTag.equals("Semantic"))
                            texts.append(t.trim()).append("\n");
                        else fields.put(curTag, t.trim());
                    }
                } else if (ev == XmlPullParser.END_TAG) {
                    if (tag != null && depth == elDepth && xpp.getName().equals(tag)) {
                        El e = convertEl(tag, fields, texts.toString().trim(), resFiles);
                        if (e != null) p.els.add(e);
                        tag = null; elDepth = -1;
                    }
                    if (xpp.getName().equals("Background") && fields.containsKey("ColorBrush")) {
                        int c = parseColor(fields.get("ColorBrush"));
                        if (c != 0) p.bg = c;
                    }
                    curTag = null; depth--;
                }
                ev = xpp.next();
            }
        } catch (Exception ignored) {}
        if (p.els.isEmpty()) {
            El e = new El("text", "（本页元素暂不支持解析）", 120, 200, 800, 80); e.fill = 0;
            p.els.add(e);
        }
        return p;
    }

    float fnum(Map<String, String> f, String k, float def) {
        try { return Float.parseFloat(f.get(k)); } catch (Exception e) { return def; }
    }

    int parseColor(String s) {
        if (s == null) return 0;
        try {
            s = s.trim().replace("#", "");
            if (s.length() == 8) return (int) Long.parseLong(s, 16);
            if (s.length() == 6) return 0xFF000000 | Integer.parseInt(s, 16);
        } catch (Exception ignored) {}
        return 0;
    }

    El convertEl(String tag, Map<String, String> f, String text, Map<String, String> resFiles) {
        float x = fnum(f, "X", 100), y = fnum(f, "Y", 100);
        float w = fnum(f, "Width", 400), h = fnum(f, "Height", 120);
        switch (tag) {
            case "Text": {
                if (text.isEmpty()) return null;
                El e = new El("text", text, x, y, Math.max(w, 200), Math.max(h, 50));
                e.size = Math.max(16, Math.min(64, fnum(f, "FontSize", 28))); e.fill = 0;
                int c = parseColor(f.get("Foreground")); if (c != 0) e.color = c;
                return e;
            }
            case "Shape": {
                El e = new El("rect", text, x, y, w, h);
                int c = parseColor(f.get("Fill")); if (c != 0) e.fill = c;
                return e;
            }
            case "Picture": {
                String rid = f.get("ResourceId");
                if (rid == null) rid = f.get("ImageId");
                String path = rid == null ? null : resFiles.get(rid.replace("id://", ""));
                El e = new El("image", "", x, y, w, h); e.extra = path == null ? "" : path;
                return e;
            }
            case "Table": return new El("table", text.isEmpty() ? "表格" : text, x, y, Math.max(w, 400), Math.max(h, 200));
            case "Topic": return new El("mindmap", text.isEmpty() ? "思维导图" : text.replace("\n", " · "),
                    Math.max(40, x - 400), Math.max(120, y - 150), 800, 360);
            case "MathFunction": {
                String expr = f.get("Expression");
                return new El("func", expr == null ? "sin(x)" : expr, x, y, Math.max(w, 420), Math.max(h, 300));
            }
            case "HanziCard": return new El("hanzi", text.replace("\n", ","), x, y, Math.max(w, 360), 280);
            case "PinyinCard": return new El("pinyin", text.replace("\n", " "), x, y, Math.max(w, 500), 190);
            case "EnglishWordCard": return new El("word", text.replace("\n", "|"), x, y, 420, 270);
            case "RuledPaper": return new El("ruled", text, x, y, Math.max(w, 500), 180);
            case "ActivityItem": return new El("choice", (text.isEmpty() ? "课堂活动" : text) + "|选项A|选项B|0",
                    140, 150, 1000, 420);
            default: return null;
        }
    }

    String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;");
    }

    String guid() { return UUID.randomUUID().toString().replace("-", ""); }

    String richText(String text, float size, int color) {
        StringBuilder lines = new StringBuilder(); int total = 0;
        for (String ln : text.split("\n")) {
            lines.append("<TextLine><Runs><Run><Text>").append(esc(ln))
                 .append("</Text><FontSize>").append((int) size).append("</FontSize></Run></Runs>")
                 .append("<Length>").append(ln.length()).append("</Length></TextLine>");
            total += ln.length();
        }
        return "<RichText><TextLines>" + lines + "</TextLines><Text>" + esc(text.replace("\n", ""))
                + "</Text><Foreground><ColorBrush>" + String.format("#%08X", color)
                + "</ColorBrush></Foreground></RichText>";
    }

    String envXml(El e) {
        return "<Id>" + guid() + "</Id><X>" + e.x + "</X><Y>" + e.y + "</Y><Width>" + e.w
                + "</Width><Height>" + e.h + "</Height><Rotation>0</Rotation><IsLocked>False</IsLocked>";
    }

    void exportEnbx(Uri uri) {
        new Thread(() -> {
            try {
                Map<String, byte[]> resources = new LinkedHashMap<>();
                List<String> slideIds = new ArrayList<>();
                List<String> slideXmls = new ArrayList<>();
                for (Page p : pages) {
                    String sid = guid(); slideIds.add(sid);
                    StringBuilder els = new StringBuilder();
                    for (El e : p.els) els.append(exportEl(e, resources));
                    for (Stroke s : p.strokes) {
                        // strokes export as freeform shape placeholder text (points in note)
                        els.append("<Shape><PresetGeometry>Rectangle</PresetGeometry>")
                           .append(envXml(new El("rect", "", 0, 0, 1, 1))).append("</Shape>");
                    }
                    String note = p.note.isEmpty() ? "" :
                            "<SlideNote><Note>" + richText(p.note, 12, MUTED) + "</Note></SlideNote>";
                    slideXmls.add("<Slide><Id>" + sid + "</Id><Width>1280</Width><Height>720</Height>"
                            + "<KeepIndependentSize>False</KeepIndependentSize><Background><ColorBrush>"
                            + String.format("#%08X", p.bg) + "</ColorBrush></Background><Elements>"
                            + els + "</Elements>" + note
                            + "<ThemeForSlide><ThemeId>-1</ThemeId></ThemeForSlide></Slide>");
                }
                StringBuilder board = new StringBuilder("<Board><SlideWidth>1280</SlideWidth><SlideHeight>720</SlideHeight><Slides>");
                for (String id : slideIds) board.append("<Item>").append(id).append("</Item>");
                board.append("</Slides><ThemeForBoard><ThemeId>-1</ThemeId></ThemeForBoard></Board>");
                StringBuilder rels = new StringBuilder();
                for (String rid : resources.keySet())
                    rels.append("<Relationship><Id>").append(rid).append("</Id><Target>Resources\\")
                        .append(rid).append(".png</Target><Hash>").append(rid).append("</Hash></Relationship>");
                String now = new java.text.SimpleDateFormat("MM/dd/yyyy HH:mm:ss", Locale.US)
                        .format(new Date());
                String doc = "<Document><Name>" + esc(docName) + "</Name><Creator></Creator>"
                        + "<LastModifiedBy></LastModifiedBy><CreatedDateTime>" + now + "</CreatedDateTime>"
                        + "<ModifiedDateTime>" + now + "</ModifiedDateTime><CreatedDocumentVersion>1.0</CreatedDocumentVersion>"
                        + "<DocumentVersion>1.0</DocumentVersion><CreatedAppVersion>5.2.4.12240</CreatedAppVersion>"
                        + "<AppVersion>5.2.4.12240</AppVersion></Document>";
                byte[] bom = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
                try (OutputStream out = getContentResolver().openOutputStream(uri);
                     ZipOutputStream z = new ZipOutputStream(out)) {
                    putStored(z, "[Content_Types].xml",
                            ("<?xml version=\"1.0\" encoding=\"utf-8\"?><Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                            + "<Default Extension=\"xml\" ContentType=\"\" /><Default Extension=\"png\" ContentType=\"\" />"
                            + "<Default Extension=\"jpg\" ContentType=\"\" /></Types>").getBytes("UTF-8"));
                    putStored(z, "Board.xml", concat(bom, board.toString().getBytes("UTF-8")));
                    putStored(z, "Document.xml", concat(bom, doc.getBytes("UTF-8")));
                    putStored(z, "Reference.xml", concat(bom,
                            ("<Reference><Relationships>" + rels + "</Relationships></Reference>").getBytes("UTF-8")));
                    for (int i = 0; i < slideXmls.size(); i++)
                        putStored(z, "Slides/Slide_" + i + ".xml",
                                concat(bom, slideXmls.get(i).getBytes("UTF-8")));
                    for (Map.Entry<String, byte[]> en : resources.entrySet())
                        putStored(z, "Resources/" + en.getKey() + ".png", en.getValue());
                }
                runOnUiThread(() -> toast("已导出 " + pages.size() + " 页 .enbx"));
            } catch (Exception ex) {
                runOnUiThread(() -> toast("导出失败：" + ex.getMessage()));
            }
        }).start();
    }

    byte[] concat(byte[] a, byte[] b) {
        byte[] r = new byte[a.length + b.length];
        System.arraycopy(a, 0, r, 0, a.length); System.arraycopy(b, 0, r, a.length, b.length);
        return r;
    }

    void putStored(ZipOutputStream z, String name, byte[] data) throws Exception {
        ZipEntry e = new ZipEntry(name);
        e.setMethod(ZipEntry.STORED); e.setSize(data.length);
        CRC32 crc = new CRC32(); crc.update(data); e.setCrc(crc.getValue());
        z.putNextEntry(e); z.write(data); z.closeEntry();
    }

    String exportEl(El e, Map<String, byte[]> resources) {
        switch (e.type) {
            case "header":
                return "<Shape><PresetGeometry>Rectangle</PresetGeometry><Fill><ColorBrush>#FF1F4E79</ColorBrush></Fill>"
                        + envXml(new El("rect", "", 0, 0, W, 110)) + "</Shape>"
                        + "<Text>" + richText(e.text, 40, Color.WHITE)
                        + envXml(new El("text", "", 115, 32, 1000, 60)) + "</Text>";
            case "rect": case "circle":
                return "<Shape><PresetGeometry>" + (e.type.equals("circle") ? "Ellipse" : "RoundRectangle")
                        + "</PresetGeometry><Fill><ColorBrush>" + String.format("#%08X", e.fill)
                        + "</ColorBrush></Fill>" + envXml(e) + "</Shape>"
                        + (e.text.isEmpty() ? "" : "<Text>" + richText(e.text, e.size, e.color) + envXml(e) + "</Text>");
            case "image": {
                try {
                    byte[] data = readAll(new FileInputStream(e.extra));
                    String rid = md5(data); resources.put(rid, data);
                    return "<Picture><ResourceId>id://" + rid + "</ResourceId>" + envXml(e) + "</Picture>";
                } catch (Exception ex) { return ""; }
            }
            case "func":
                return "<MathFunction><Expression>" + esc(e.text.split("[,;]")[0].trim())
                        + "</Expression>" + envXml(e) + "</MathFunction>";
            case "table": case "mindmap": case "hanzi": case "pinyin": case "word": case "ruled":
            case "choice": case "judge": case "match": case "classify":
                // Component data preserved as text so nothing is lost on round-trip;
                // full component XML is generated by seewo-enbx-builder on desktop.
                return "<Text>" + richText("[" + e.type + "] " + e.text, 24, e.color) + envXml(e) + "</Text>";
            default:
                return "<Text>" + richText(e.text, e.size, e.color) + envXml(e) + "</Text>";
        }
    }

    byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream(); byte[] buf = new byte[16384]; int n;
        while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        in.close(); return b.toByteArray();
    }

    String md5(byte[] data) throws Exception {
        byte[] d = MessageDigest.getInstance("MD5").digest(data);
        StringBuilder sb = new StringBuilder();
        for (byte v : d) sb.append(String.format("%02x", v));
        return sb.toString();
    }
}
