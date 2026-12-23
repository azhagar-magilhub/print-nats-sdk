package com.magilhub.printnats.desktop.render;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.magilhub.printnats.model.Receipt;
import com.magilhub.printnats.render.RenderResult;
import com.magilhub.printnats.render.ThermalKotRenderer;

import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.Charset;
import java.text.SimpleDateFormat;
import java.util.Date;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Template 6 through the real Java2D rasteriser — the only place the bitmap path runs on the JVM
 * (the Android twin needs a device). Also writes the ticket to
 * {@code <java.io.tmpdir>/printnats-t6-kot.bin} so it can be sent straight to a printer:
 * {@code cat /tmp/printnats-t6-kot.bin | nc -w 20 <printer-ip> 9100}.
 */
public class T6KotBitmapRendererTest {
    private static final Charset LATIN1 = Charset.forName("ISO-8859-1");
    /** GS v 0 — the ESC/POS raster-bitmap command. */
    private static final String RASTER = "\u001Dv0";

    /** Same fixture as core's KotT6ImageModeTest; repeated because core's test classes are not on this classpath. */
    private static Receipt t6Receipt() {
        return t6Receipt(null);
    }

    /** {@code kotFontSize}: uiFeatureFlags.kotFontSize as it rides in the KOT payload; null = not sent. */
    private static Receipt t6Receipt(String kotFontSize) {
        Date now = new Date();
        JsonObject it = new JsonObject();
        it.addProperty("quantity", "1");
        it.addProperty("itemName", "chicken biryani");
        it.addProperty("categoryName", "Mains");
        it.addProperty("comment", "extra spicy");
        JsonObject op = new JsonObject();
        op.addProperty("optionName", "Spice:hot");
        op.addProperty("quantity", "1");
        JsonArray ops = new JsonArray();
        ops.add(op);
        it.add("options", ops);
        JsonArray items = new JsonArray();
        items.add(it);

        JsonObject r = new JsonObject();
        r.addProperty("templateNo", "6");
        r.addProperty("currentDate", new SimpleDateFormat("MM/dd/yy").format(now));
        r.addProperty("currentTime", new SimpleDateFormat("hh:mm a").format(now));
        r.addProperty("orderNo", "042217");
        r.addProperty("orderDate", "10/30/2026");
        r.addProperty("orderTime", "07:15:02 PM");
        r.addProperty("orderTypeGroup", "Dine In");
        r.addProperty("orderType", "D");
        r.addProperty("isAutoPrint", false);
        r.addProperty("isPaymentDone", true);
        r.addProperty("showUpperCaseItemName", "false");
        r.addProperty("showKotNumber", "true");
        r.addProperty("kotNo", "0171");
        r.addProperty("serverStaffName", "Nancy S");
        r.addProperty("tableName", "B6");
        r.addProperty("guestCount", "4");
        r.addProperty("buzzerNo", "17");
        r.addProperty("fullName", "Arun Kumar");
        r.addProperty("comment", "no onions please");
        r.addProperty("isCustomizationCountRequired", true);
        r.add("items", items);
        if (kotFontSize != null) r.addProperty("kotFontSize", kotFontSize);
        return new Gson().fromJson(r, Receipt.class);
    }

    private static RenderResult renderT6(boolean is58mm) {
        return ThermalKotRenderer.render(t6Receipt(), "Tandoor", true, is58mm, 0,
                System.currentTimeMillis(), new T6KotBitmapRenderer());
    }

    @Test
    public void template6PrintsAsOneBitmap() throws Exception {
        RenderResult res = renderT6(false);
        assertFalse("skipped: " + res.skipReason, res.isSkipped());
        assertNotNull(res.bytes);
        String ascii = new String(res.bytes, LATIN1);
        assertTrue("emits a raster image", ascii.contains(RASTER));
        // The whole ticket is drawn, so none of its text travels as characters.
        assertFalse("item text must not be sent as text", ascii.contains("Chicken Biryani"));
        assertFalse("header must not be sent as text", ascii.contains("ORDER:"));
        // A drawn ticket is far bigger than the ~1.3 KB text one.
        assertTrue("raster is substantial: " + res.bytes.length, res.bytes.length > 20000);

        File out = new File(System.getProperty("java.io.tmpdir"), "printnats-t6-kot.bin");
        try (FileOutputStream f = new FileOutputStream(out)) {
            f.write(res.bytes);
        }
        System.out.println("T6 image KOT: " + res.bytes.length + " bytes -> " + out);
    }

    /** Rows of the first GS v 0 raster in the stream: {bytesPerRow, rows, firstInkRow, lastInkRow, endOffset}. */
    private static int[] raster(byte[] b) {
        int at = new String(b, LATIN1).indexOf(RASTER);
        assertTrue("no raster", at >= 0);
        int w = (b[at + 4] & 0xFF) | (b[at + 5] & 0xFF) << 8;
        int h = (b[at + 6] & 0xFF) | (b[at + 7] & 0xFF) << 8;
        int first = -1, last = -1;
        for (int r = 0; r < h; r++) {
            for (int x = 0; x < w; x++) {
                if (b[at + 8 + r * w + x] != 0) {
                    if (first < 0) first = r;
                    last = r;
                    break;
                }
            }
        }
        return new int[]{w, h, first, last, at + 8 + w * h};
    }

    /**
     * MerchantApp a8b6f6376 / 2cdec1d24 / 446241f6c: 5 blank lines (150 px) above the first line and under
     * the last one are part of the bitmap, and the cut follows the image directly.
     */
    @Test
    public void blankSpaceAboveAndBelowIsInTheBitmapAndTheCutFollowsIt() {
        byte[] bytes = renderT6(false).bytes;
        int[] r = raster(bytes);
        assertEquals("80 mm is 576 px wide", 72, r[0]);
        assertTrue("blank rows above the first line: " + r[2], r[2] >= 150 && r[2] < 200);
        int below = r[1] - 1 - r[3];
        assertTrue("blank rows under the last line: " + below, below >= 150 && below < 200);
        // Nothing but the cut (GS V 1) after the image.
        assertEquals(bytes.length - 3, r[4]);
        assertEquals(0x1D, bytes[r[4]]);
        assertEquals(0x56, bytes[r[4] + 1]);
        assertEquals(0x01, bytes[r[4] + 2]);
    }

    private static int[] rasterAt(String kotFontSize) {
        return raster(ThermalKotRenderer.render(t6Receipt(kotFontSize), "Tandoor", true, false, 0,
                System.currentTimeMillis(), new T6KotBitmapRenderer()).bytes);
    }

    /**
     * MerchantApp 9b685f4f8: uiFeatureFlags.kotFontSize 2 / 3 print the whole ticket at 1.2x / 1.4x; unset,
     * blank, "1" or anything else is the base size. The blank space above the first line does not scale.
     */
    @Test
    public void kotFontSizeScalesTheTicketAndUnsetIsTheBaseSize() {
        int[] unset = rasterAt(null);
        int inkUnset = unset[3] - unset[2];
        for (String same : new String[]{"", "1", "7", "big"}) {
            int[] r = rasterAt(same);
            assertEquals("kotFontSize=" + same + " rows", unset[1], r[1]);
            assertEquals("kotFontSize=" + same + " first ink row", unset[2], r[2]);
            assertEquals("kotFontSize=" + same + " last ink row", unset[3], r[3]);
        }
        int[] two = rasterAt("2");
        int[] three = rasterAt("3");
        int inkTwo = two[3] - two[2];
        int inkThree = three[3] - three[2];
        assertEquals("paper width does not change", unset[0], three[0]);
        assertTrue("level 2 is about 1.2x: " + inkUnset + " -> " + inkTwo, inkTwo > inkUnset * 1.12 && inkTwo < inkUnset * 1.45);
        assertTrue("level 3 is about 1.4x: " + inkUnset + " -> " + inkThree, inkThree > inkTwo && inkThree > inkUnset * 1.3);
        assertTrue("top blank space stays ~150 px: " + three[2], three[2] >= 150 && three[2] < 215);
    }

    @Test
    public void narrowPaperRastersToo() {
        RenderResult res = renderT6(true);
        assertFalse(res.isSkipped());
        assertTrue(new String(res.bytes, LATIN1).contains(RASTER));
        // 432 px of 58 mm paper against 576 px of 80 mm — the same ticket, fewer bytes per row.
        assertTrue(res.bytes.length < renderT6(false).bytes.length);
    }
}
