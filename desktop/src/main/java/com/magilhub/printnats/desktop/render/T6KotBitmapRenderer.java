package com.magilhub.printnats.desktop.render;

import com.magilhub.printnats.desktop.render.compat.Context;
import com.magilhub.printnats.desktop.render.compat.Bitmap;
import com.magilhub.printnats.desktop.render.compat.Canvas;
import com.magilhub.printnats.desktop.render.compat.Color;
import com.magilhub.printnats.desktop.render.compat.Paint;
import com.magilhub.printnats.desktop.render.compat.Typeface;

import com.magilhub.printnats.desktop.render.legacy.escpos.EscPosPrinterCommands;
import com.magilhub.printnats.render.KotLineDesc;
import com.magilhub.printnats.spi.ScaledKotBitmapRenderer;

import java.util.ArrayList;
import java.util.List;

/**
 * Desktop twin of {@code com.magilhub.printnats.android.render.T6KotBitmapRenderer}, drawing through the
 * {@code render.compat} Java2D shim instead of {@code android.graphics}. Hand-written, like
 * {@link ReceiptLogoCache} — {@code legacy/copy-from-android.sh} only regenerates the {@code legacy} tree,
 * so KEEP THIS IN STEP with the Android class by hand (see docs/desktop-receipt-port-notes.md).
 *
 * <p>Template 6 KOT as one bitmap — MerchantApp's image mode, ported from
 * {@code PrintUtil.renderT6KotBitmap} / {@code wrapT6Text} / {@code convertToBlackAndWhite}
 * (Release-44: {@code 2cdec1d24}, {@code 8ad7f0273}, {@code 44b30074a}, {@code 5ab890967}, and the
 * top / bottom blank space of {@code a8b6f6376} / {@code 446241f6c}) with the drawing code unchanged.
 *
 * <p>Why a bitmap at all: thermal text mode only has the firmware steps (B 1x1, A 1x1, B 2x1, A 1x2,
 * B 2x2, A 2x2), and the sizes T6 settled on sit between A 1x1 and B 2x2. Drawing it instead means any pixel size, and the Outfit faces the receipts already use.
 *
 * <p>The Outfit TTFs are resolved by the compat {@code AssetManager} from the bundled resources, the same
 * ones the Java2D receipt renderer uses. Missing them gets {@code null} back and
 * {@code ThermalKotRenderer} falls back to T6 text mode rather than dropping the ticket.
 */
public final class T6KotBitmapRenderer implements ScaledKotBitmapRenderer {

    // Template 6 sizes in printer pixels (203 dpi; firmware Font A 1x1 is 24 px tall). MerchantApp
    // Release-44: about 12% up from the first cut (5ab890967). These are the base sizes (level 1);
    // uiFeatureFlags.kotFontSize = 2 or 3 prints the whole ticket at 1.2x / 1.4x.
    private static final float T6_PX_HEAD = 40f;
    private static final float T6_PX_KEY = 36f;
    private static final float T6_PX_ITEM = 38f;
    // Modifiers / item notes: bold, one step up (was 28 px Regular) so they stand out under the item
    // (SKV Cumming, 16 Dec 2026).
    private static final float T6_PX_MODIFIER = 36f;
    private static final float T6_PX_META = 29f;
    private static final int T6_DIVIDER_PX = 16;
    // Divider dashes: 4 px thick, 12 px long, 6 px gap (were 2 / 6 / 4) - the thin dashes barely showed on
    // thermal paper (SKV Cumming, 17 Dec 2026). The row stays T6_DIVIDER_PX tall.
    private static final float T6_DIVIDER_STROKE_PX = 4f;
    private static final float T6_DASH_PX = 12f;
    private static final float T6_DASH_GAP_PX = 6f;
    // Extra space around every item and modifier line, split above / below, times the font scale; and the
    // modifier indent, a quarter of the printable width (SKV Cumming, 18 Dec 2026).
    private static final int T6_ITEM_GAP_PX = 14;
    private static final float T6_MODIFIER_INDENT_FRACTION = 0.25f;
    // Blank space above the first line, so the ticket header stays readable when the KOT is slid under a
    // ticket rail / shelf (SKV Cumming, 16 Dec 2026): the 5 lines the text templates feed
    // (ThermalKotRenderer.KOT_TOP_BLANK_LINES); a firmware line is 30 dots at 203 dpi, so 150 px (~19 mm).
    private static final int KOT_TOP_BLANK_LINES = 5;
    private static final int T6_TOP_FEED_PX = KOT_TOP_BLANK_LINES * 30;
    // Blank space under the last line, in place of the feed the text KOT sends before its cut (the cut
    // follows the image directly): the same 5 lines as the top.
    private static final int T6_BOTTOM_FEED_PX = T6_TOP_FEED_PX;

    private final Context context;

    public T6KotBitmapRenderer() {
        this(new Context());
    }

    public T6KotBitmapRenderer(Context context) {
        this.context = context.getApplicationContext();
    }

    @Override
    public byte[] render(List<KotLineDesc> lines, boolean is58mm) {
        return render(lines, is58mm, 1f);
    }

    /** {@code scale}: uiFeatureFlags.kotFontSize 1 | 2 | 3 as 1x / 1.2x / 1.4x (ThermalKotRenderer.t6FontScale). */
    @Override
    public byte[] render(List<KotLineDesc> lines, boolean is58mm, float scale) {
        Bitmap kotImage = null;
        Bitmap kotBw = null;
        try {
            kotImage = renderT6KotBitmap(context, lines, is58mm, scale, scale);
            kotBw = convertToBlackAndWhite(kotImage);
            return EscPosPrinterCommands.bitmapToBytes(kotBw);
        } catch (Throwable e) {
            // Missing font asset, OOM, anything: let the caller print T6 in text mode instead — but
            // say so, or a font that stopped shipping looks like "T6 just prints small".
            System.err.println("PrintNats: T6 KOT bitmap failed, falling back to text mode: " + e);
            return null;
        } finally {
            if (kotBw != null) kotBw.recycle();
            if (kotImage != null) kotImage.recycle();
        }
    }

    /** Draws the Template 6 KOT lines on a white bitmap the width of the paper (576 px for 80mm,
     *  432 px for 58mm, as the image receipt), wrapping long lines on word boundaries. `scale`
     *  multiplies every size (header, meta, items, dividers); `modifierScale` the modifier lines. */
    private static Bitmap renderT6KotBitmap(Context context, List<KotLineDesc> lines, boolean is58mm,
                                            float scale, float modifierScale) {
        if (scale <= 0f) scale = 1f;
        if (modifierScale <= 0f) modifierScale = scale;
        int dividerPx = Math.round(T6_DIVIDER_PX * scale);
        int width = is58mm ? 432 : 576;
        int margin = 8;
        int contentWidth = width - margin * 2;
        Typeface regular = Typeface.createFromAsset(context.getAssets(), "fonts/Outfit/Outfit-Regular.ttf");
        Typeface medium = Typeface.createFromAsset(context.getAssets(), "fonts/Outfit/Outfit-Medium.ttf");
        Typeface semiBold = Typeface.createFromAsset(context.getAssets(), "fonts/Outfit/Outfit-SemiBold.ttf");
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(Color.BLACK);

        // Layout pass: one entry per printed row (null text = divider).
        List<String> rowText = new ArrayList<>();
        List<float[]> rowStyle = new ArrayList<>(); // {px, typefaceIndex, centre, indentPx, gapAbove, gapBelow}
        float modifierIndent = contentWidth * T6_MODIFIER_INDENT_FRACTION;
        int itemGap = Math.round(T6_ITEM_GAP_PX * scale);
        int height = margin + T6_TOP_FEED_PX;
        for (KotLineDesc d : lines) {
            String text = d.text == null ? "" : d.text;
            if (!text.isEmpty() && text.replace("-", "").replace("=", "").isEmpty()) {
                rowText.add(null);
                rowStyle.add(null);
                height += dividerPx;
                continue;
            }
            float px;
            int face;
            switch (d.size) {
                case KotLineDesc.T6_ROLE_HEAD: px = T6_PX_HEAD * scale; face = 2; break;
                case KotLineDesc.T6_ROLE_KEY: px = T6_PX_KEY * scale; face = 2; break;
                case KotLineDesc.T6_ROLE_ITEM: px = T6_PX_ITEM * scale; face = 1; break;
                case KotLineDesc.T6_ROLE_MODIFIER: px = T6_PX_MODIFIER * modifierScale; face = 2; break;
                default: px = T6_PX_META * scale; face = 0; break;
            }
            paint.setTextSize(px);
            paint.setTypeface(face == 2 ? semiBold : face == 1 ? medium : regular);
            boolean isModifier = d.size == KotLineDesc.T6_ROLE_MODIFIER;
            boolean spaced = isModifier || d.size == KotLineDesc.T6_ROLE_ITEM;
            float indent = isModifier ? modifierIndent : 0f;
            if (isModifier) text = text.trim();
            List<String> wrapped = wrapT6Text(text, paint, contentWidth - Math.round(indent));
            for (int r = 0; r < wrapped.size(); r++) {
                // The extra space goes around the whole line, not between its wrapped rows.
                float gapAbove = spaced && r == 0 ? itemGap / 2 : 0;
                float gapBelow = spaced && r == wrapped.size() - 1 ? itemGap - itemGap / 2 : 0;
                rowText.add(wrapped.get(r));
                rowStyle.add(new float[]{px, face, d.center ? 1 : 0, indent, gapAbove, gapBelow});
                height += Math.round(px * 1.25f) + Math.round(gapAbove) + Math.round(gapBelow);
            }
        }
        height += margin + T6_BOTTOM_FEED_PX;

        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(Color.WHITE);
        float y = margin + T6_TOP_FEED_PX;
        Paint dividerPaint = new Paint();
        dividerPaint.setColor(Color.BLACK);
        dividerPaint.setStrokeWidth(T6_DIVIDER_STROKE_PX);
        for (int i = 0; i < rowText.size(); i++) {
            String row = rowText.get(i);
            if (row == null) {
                float mid = y + dividerPx / 2f;
                for (float x = margin; x < width - margin; x += T6_DASH_PX + T6_DASH_GAP_PX) {
                    canvas.drawLine(x, mid, Math.min(x + T6_DASH_PX, width - margin), mid, dividerPaint);
                }
                y += dividerPx;
                continue;
            }
            float[] style = rowStyle.get(i);
            int face = (int) style[1];
            paint.setTextSize(style[0]);
            paint.setTypeface(face == 2 ? semiBold : face == 1 ? medium : regular);
            float x = style[2] == 1 ? (width - paint.measureText(row)) / 2f : margin + style[3];
            y += Math.round(style[4]);
            canvas.drawText(row, Math.max(margin, x), y + style[0], paint);
            y += Math.round(style[0] * 1.25f) + Math.round(style[5]);
        }
        return bitmap;
    }

    /** Word-wraps `text` to `maxWidth` px, keeping its leading indent on every wrapped row. A note typed
     *  with Enter carries "\n"; drawText cannot break a line, so split on "\n" first and word-wrap each
     *  line. Text without "\n" goes straight to the line wrapper. */
    private static List<String> wrapT6Text(String text, Paint paint, int maxWidth) {
        if (text == null || text.indexOf('\n') < 0 && text.indexOf('\r') < 0) {
            return wrapT6TextLine(text, paint, maxWidth);
        }
        List<String> rows = new ArrayList<>();
        for (String line : text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1)) {
            List<String> wrapped = wrapT6TextLine(line, paint, maxWidth);
            if (wrapped.isEmpty()) {
                rows.add("");
            } else {
                rows.addAll(wrapped);
            }
        }
        return rows;
    }

    private static List<String> wrapT6TextLine(String text, Paint paint, int maxWidth) {
        List<String> rows = new ArrayList<>();
        if (paint.measureText(text) <= maxWidth) {
            rows.add(text);
            return rows;
        }
        int indentEnd = 0;
        while (indentEnd < text.length() && text.charAt(indentEnd) == ' ') indentEnd++;
        String indent = text.substring(0, indentEnd);
        StringBuilder row = new StringBuilder(indent);
        for (String word : text.substring(indentEnd).split(" ")) {
            String candidate = row.length() > indent.length() ? row + " " + word : row + word;
            if (paint.measureText(candidate) <= maxWidth || row.length() == indent.length()) {
                row = new StringBuilder(candidate);
            } else {
                rows.add(row.toString());
                row = new StringBuilder(indent + word);
            }
        }
        rows.add(row.toString());
        return rows;
    }

    /** 1-bit threshold at mid grey — PrintUtil.convertToBlackAndWhite, unchanged. */
    private static Bitmap convertToBlackAndWhite(Bitmap original) {
        int width = original.getWidth();
        int height = original.getHeight();
        Bitmap bw = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        int threshold = 127;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int pixel = original.getPixel(x, y);
                int gray = (Color.red(pixel) + Color.green(pixel) + Color.blue(pixel)) / 3;
                if (gray < threshold) {
                    bw.setPixel(x, y, Color.BLACK);
                } else {
                    bw.setPixel(x, y, Color.WHITE);
                }
            }
        }
        return bw;
    }
}
