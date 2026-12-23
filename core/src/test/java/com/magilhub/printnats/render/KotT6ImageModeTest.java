package com.magilhub.printnats.render;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.magilhub.printnats.model.Receipt;

import org.junit.Test;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Template 6 line ROLES and layout in image mode — the half of MerchantApp's image-mode T6
 * (Release-44: {@code 44b30074a}, {@code 10c65bded}) that is pure logic and so can be checked on the JVM. The bitmap itself needs
 * a Canvas, so it is exercised by the desktop Java2D test and by a real print.
 *
 * <p>Text mode (no rasteriser) must keep the firmware sizes — that is what the thermal parity suite
 * compares byte-for-byte against MerchantApp's current tip, so it is asserted here too.
 */
public class KotT6ImageModeTest {
    private static final Gson GSON = new Gson();

    private static JsonObject item(String qty, String name, String cat, String comment, String... opts) {
        JsonObject it = new JsonObject();
        it.addProperty("quantity", qty);
        it.addProperty("itemName", name);
        it.addProperty("categoryName", cat);
        if (comment != null) it.addProperty("comment", comment);
        JsonArray ops = new JsonArray();
        for (String o : opts) {
            JsonObject op = new JsonObject();
            op.addProperty("optionName", o);
            op.addProperty("quantity", "1");
            ops.add(op);
        }
        it.add("options", ops);
        return it;
    }

    public static Receipt t6Receipt() {
        return receipt("6");
    }

    /** The same ticket on another thermal template. */
    private static Receipt receipt(String templateNo) {
        Date now = new Date();
        JsonObject r = new JsonObject();
        r.addProperty("templateNo", templateNo);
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
        JsonArray items = new JsonArray();
        items.add(item("1", "chicken biryani", "Mains", "extra spicy", "Spice:hot"));
        r.add("items", items);
        return GSON.fromJson(r, Receipt.class);
    }

    private static KotLineDesc find(List<KotLineDesc> lines, String startsWith) {
        for (KotLineDesc d : lines) {
            if (d.text != null && d.text.trim().startsWith(startsWith)) return d;
        }
        throw new AssertionError("no line starting with " + startsWith);
    }

    private static List<KotLineDesc> t6Lines(boolean imageMode) {
        return KotLines.build(t6Receipt(), true, "Tandoor", 46,
                imageMode ? KotLineDesc.T6_ROLE_ITEM : 2,
                imageMode ? KotLineDesc.T6_ROLE_MODIFIER : KotLineDesc.SIZE_NORMAL,
                "title", true, imageMode, 0L);
    }

    @Test
    public void imageModeTagsEachLineWithItsRole() {
        List<KotLineDesc> L = t6Lines(true);
        // Head: the ORDER line (with the customer's name) and the order type / source sit above the key lines.
        assertEquals(KotLineDesc.T6_ROLE_HEAD, find(L, "ORDER:").size);
        assertEquals(KotLineDesc.T6_ROLE_HEAD, find(L, "Dine In").size);
        // Key: Ticket #, REPRINT.
        assertEquals(KotLineDesc.T6_ROLE_KEY, find(L, "Ticket #:").size);
        assertEquals(KotLineDesc.T6_ROLE_KEY, find(L, "*** REPRINT ***").size);
        // Item: items, order note, table.
        assertEquals(KotLineDesc.T6_ROLE_ITEM, find(L, "1  Chicken Biryani").size);
        assertEquals(KotLineDesc.T6_ROLE_ITEM, find(L, "no onions please").size);
        assertEquals(KotLineDesc.T6_ROLE_ITEM, find(L, "Table:").size);
        // Modifier: the group line, the option line and the item note.
        assertEquals(KotLineDesc.T6_ROLE_MODIFIER, find(L, "Spice").size);
        assertEquals(KotLineDesc.T6_ROLE_MODIFIER, find(L, "1  Hot").size);
        assertEquals(KotLineDesc.T6_ROLE_MODIFIER, find(L, "Extra Spicy").size);
        // Meta: the date / Printed lines keep the normal size, so they draw at T6_PX_META.
        assertEquals(KotLineDesc.SIZE_NORMAL, find(L, "10/30/2026").size);
        assertEquals(KotLineDesc.SIZE_NORMAL, find(L, "Printed:").size);
    }

    private static boolean has(List<KotLineDesc> lines, String startsWith) {
        for (KotLineDesc d : lines) {
            if (d.text != null && d.text.trim().startsWith(startsWith)) return true;
        }
        return false;
    }

    private static List<KotLineDesc> t6Lines(Receipt r, boolean imageMode) {
        return KotLines.build(r, true, "Tandoor", 46,
                imageMode ? KotLineDesc.T6_ROLE_ITEM : 2,
                imageMode ? KotLineDesc.T6_ROLE_MODIFIER : KotLineDesc.SIZE_NORMAL,
                "title", true, imageMode, 0L);
    }

    /**
     * MerchantApp 44b30074a: the customer's name rides on the ORDER line, the phone prints centred right
     * under it at the ORDER size, and the separate name / phone block, the Server line, the Order # line
     * and (446241f6c) the Sent line are gone. Ticket # and REPRINT stay.
     */
    @Test
    public void nameRidesOnTheOrderLineAndPhoneSitsUnderIt() {
        Receipt r = t6Receipt();
        r.setPhone("9876543210");
        for (boolean imageMode : new boolean[]{true, false}) {
            String mode = imageMode ? "image" : "text";
            List<KotLineDesc> L = t6Lines(r, imageMode);
            int order = -1;
            for (int i = 0; i < L.size(); i++) if (L.get(i).text.startsWith("ORDER:")) order = i;
            assertTrue(mode, order >= 0);
            assertEquals(mode, "ORDER: 17 - Arun Kumar", L.get(order).text);
            assertTrue(mode, L.get(order).center);
            KotLineDesc phone = L.get(order + 1);
            assertEquals(mode, "9876543210", phone.text);
            assertTrue(mode, phone.center);
            assertEquals(mode, L.get(order).size, phone.size);
            assertEquals(mode, imageMode ? KotLineDesc.T6_ROLE_HEAD : 2, phone.size);
            // Printed once each: no separate customer block further down.
            int names = 0, phones = 0;
            for (KotLineDesc d : L) {
                if (d.text.contains("Arun Kumar")) names++;
                if (d.text.contains("9876543210")) phones++;
            }
            assertEquals(mode, 1, names);
            assertEquals(mode, 1, phones);
            assertFalse(mode, has(L, "Server:"));
            assertFalse(mode, has(L, "Order #:"));
            assertFalse(mode, has(L, "Sent:"));
            assertTrue(mode, has(L, "Ticket #: 0171"));
            assertTrue(mode, has(L, "*** REPRINT ***"));
            // The buzzer took the ORDER line, so the table still has its own line.
            assertTrue(mode, has(L, "Table:B6"));
        }
    }

    /** ORDER line reference: buzzer, else table, else "*" (10c65bded, was "-"); the name alone when neither. */
    @Test
    public void orderLineFallsBackToTableThenNameThenStar() {
        Receipt table = t6Receipt();
        table.setBuzzerNo("");
        assertEquals("ORDER: B6 - Arun Kumar", find(t6Lines(table, true), "ORDER:").text);
        // The table is on the ORDER line already — no "Table:" line of its own.
        assertFalse(has(t6Lines(table, true), "Table:"));

        Receipt nameOnly = t6Receipt();
        nameOnly.setBuzzerNo(null);
        nameOnly.setTableName(null);
        assertEquals("ORDER: Arun Kumar", find(t6Lines(nameOnly, true), "ORDER:").text);

        Receipt nothing = t6Receipt();
        nothing.setBuzzerNo(" ");
        nothing.setTableName("");
        nothing.setFullName("  ");
        assertEquals("ORDER: *", find(t6Lines(nothing, true), "ORDER:").text);
        assertEquals("ORDER: *", find(t6Lines(nothing, false), "ORDER:").text);

        Receipt buzzerOnly = t6Receipt();
        buzzerOnly.setFullName(null);
        assertEquals("ORDER: 17", find(t6Lines(buzzerOnly, true), "ORDER:").text);
    }

    /** MerchantApp 0ea4827ea: Template 6 always closes the table / guests block with a divider. */
    @Test
    public void dividerUnderTheGuestCountEvenWithNothingBeforeTheItems() {
        Receipt r = t6Receipt();
        r.setFullName(null);
        r.setComment(null);
        List<KotLineDesc> L = t6Lines(r, true);
        int guests = -1;
        for (int i = 0; i < L.size(); i++) if (L.get(i).text.startsWith("Guests:")) guests = i;
        assertTrue(guests >= 0);
        assertTrue(L.get(guests + 1).text.replace("-", "").isEmpty());
        assertTrue(L.get(guests + 2).text.contains("Chicken Biryani"));
    }

    /** The Template 6 changes stay in Template 6: Template 5 keeps Server, Order # and its customer block. */
    @Test
    public void otherTemplatesKeepServerOrderNoAndTheCustomerBlock() {
        Receipt r = t6Receipt();
        r.setPhone("9876543210");
        List<KotLineDesc> L = KotLines.build(r, true, "Tandoor", 46,
                KotLineDesc.SIZE_NORMAL, KotLineDesc.SIZE_NORMAL, "title", false, false, 0L);
        assertFalse(has(L, "ORDER:"));
        assertEquals("Server: Nancy S", find(L, "Server:").text);
        assertEquals("Order #: 042217", find(L, "Order #:").text);
        assertEquals("Arun Kumar", find(L, "Arun Kumar").text);
        assertEquals("9876543210", find(L, "9876543210").text);
        assertEquals("  Buzzer #: 17", find(L, "Buzzer #:").text.replaceAll("\\s+$", ""));
    }

    // ---- bytes ---------------------------------------------------------------------------------------

    private static final java.nio.charset.Charset LATIN1 = java.nio.charset.StandardCharsets.ISO_8859_1;
    /** What EscPosWriter emits for a cut (GS V 1). */
    private static final String CUT = "\u001DV\u0001";

    private static String render(String template, com.magilhub.printnats.spi.KotBitmapRenderer raster) {
        Receipt r = receipt(template);
        RenderResult res = ThermalKotRenderer.render(r, "Tandoor", true, false, 0, System.currentTimeMillis(), raster);
        assertFalse(res.isSkipped());
        return new String(res.bytes, LATIN1);
    }

    /**
     * MerchantApp a8b6f6376: every thermal text KOT starts with 5 blank lines, so the header stays readable
     * under a ticket rail — Templates 2 / 4 / 5, the default template (was 2) and the Template 6 text fallback.
     */
    @Test
    public void everyTextKotStartsWithFiveBlankLines() {
        assertEquals(5, ThermalKotRenderer.KOT_TOP_BLANK_LINES);
        for (String template : new String[]{"1", "2", "4", "5", "6"}) {
            String ascii = render(template, null);
            String title = "1".equals(template) ? "REPRINTED" : "Tandoor KOT";
            int at = ascii.indexOf(title);
            assertTrue("T" + template, at > 0);
            String head = ascii.substring(0, at);
            int feeds = 0;
            for (int i = 0; i < head.length(); i++) if (head.charAt(i) == '\n') feeds++;
            assertEquals("T" + template + " line feeds above the first line", 5, feeds);
        }
    }

    /**
     * MerchantApp 446241f6c: the cut follows the Template 6 image directly — no text or feed in between
     * (the top / bottom blank space is inside the bitmap).
     */
    @Test
    public void imageModeCutsRightAfterTheImage() {
        final byte[] image = "<<T6-IMAGE>>".getBytes(LATIN1);
        String ascii = render("6", (lines, is58mm) -> image);
        assertTrue(ascii.endsWith("<<T6-IMAGE>>" + CUT));
        assertFalse("no line feeds around the image", ascii.contains("\n"));
        assertFalse("ticket text is not sent as text", ascii.contains("ORDER:"));
    }

    @Test
    public void textModeKeepsTheFirmwareSizes() {
        List<KotLineDesc> L = t6Lines(false);
        // Everything keyed is bold Font A 1x1 (size2) — no role markers leak into the ESC/POS path.
        assertEquals(2, find(L, "ORDER:").size);
        assertEquals(2, find(L, "Dine In").size);
        assertEquals(2, find(L, "Ticket #:").size);
        assertEquals(2, find(L, "*** REPRINT ***").size);
        assertEquals(2, find(L, "1  Chicken Biryani").size);
        assertEquals(KotLineDesc.SIZE_NORMAL, find(L, "Spice").size);
        for (KotLineDesc d : L) {
            assertTrue("role marker in text mode: " + d.size + " on " + d.text, d.size <= KotLineDesc.SIZE_MAX);
        }
    }

    /**
     * The T6 item block, pinned line for line. Template 6 no longer matches MerchantApp byte-for-byte
     * (it is a bitmap, and these indents were widened on request 2026-10-30), so the thermal parity suite
     * skips it and this is what guards the layout instead.
     */
    @Test
    public void template6OpensUpTheItemBlock() {
        for (boolean imageMode : new boolean[]{true, false}) {
            List<KotLineDesc> L = t6Lines(imageMode);
            String mode = imageMode ? "image" : "text";
            // Two spaces between the quantity and the name, not one.
            assertEquals(mode, "1  Chicken Biryani", find(L, "1  Chicken").text);
            // The modifier block is indented under its item: group 2, option 3, note 3.
            assertEquals(mode, "  Spice", find(L, "Spice").text);
            assertEquals(mode, "   1  Hot", find(L, "1  Hot").text);
            assertEquals(mode, "   Extra Spicy", find(L, "Extra Spicy").text);
        }
    }

    /** customizationCountRequired off ⇒ no count, and no gap left behind where it would have been. */
    @Test
    public void withoutTheCountConfigTheModifierStillSitsUnderItsGroup() {
        Receipt r = t6Receipt();
        r.setIsCustomizationCountRequired(false);
        List<KotLineDesc> L = KotLines.build(r, true, "Tandoor", 46, KotLineDesc.T6_ROLE_ITEM,
                KotLineDesc.T6_ROLE_MODIFIER, "title", true, true, 0L);
        assertEquals("  Spice", find(L, "Spice").text);
        assertEquals("   Hot", find(L, "Hot").text);
    }

    /** Templates 1-5 keep MerchantApp's exact spacing — the parity suite still compares them byte-for-byte. */
    @Test
    public void otherTemplatesKeepTheLegacySpacing() {
        List<KotLineDesc> L = KotLines.build(t6Receipt(), true, "Tandoor", 46,
                KotLineDesc.SIZE_NORMAL, KotLineDesc.SIZE_NORMAL, "title", false, false, 0L);
        assertEquals("1 Chicken Biryani", find(L, "1 Chicken").text);
        assertEquals("Spice", find(L, "Spice").text);
        assertEquals(" 1 Hot", find(L, "1 Hot").text);
        assertEquals("  Extra Spicy", find(L, "Extra Spicy").text);
    }

    @Test
    public void layoutIsTheSameInBothModes() {
        List<KotLineDesc> image = t6Lines(true);
        List<KotLineDesc> text = t6Lines(false);
        assertEquals(text.size(), image.size());
        for (int i = 0; i < text.size(); i++) {
            assertEquals("line " + i, text.get(i).text, image.get(i).text);
            assertEquals("line " + i + " centre", text.get(i).center, image.get(i).center);
        }
    }

    @Test
    public void withoutARasteriserTemplate6FallsBackToText() {
        RenderResult res = ThermalKotRenderer.render(t6Receipt(), "Tandoor", true, false, 0,
                System.currentTimeMillis());
        assertFalse(res.isSkipped());
        assertNotNull(res.bytes);
        String ascii = new String(res.bytes, java.nio.charset.StandardCharsets.ISO_8859_1);
        assertTrue("text mode prints the item as text", ascii.contains("Chicken Biryani"));
        assertFalse("text mode emits no raster", ascii.contains("\u001Dv0"));
    }

    @Test
    public void aRasteriserThatGivesUpStillPrintsTheTicket() {
        RenderResult res = ThermalKotRenderer.render(t6Receipt(), "Tandoor", true, false, 0,
                System.currentTimeMillis(), (lines, is58mm) -> null);
        assertFalse(res.isSkipped());
        String ascii = new String(res.bytes, java.nio.charset.StandardCharsets.ISO_8859_1);
        assertTrue("falls back to the text ticket", ascii.contains("Chicken Biryani"));
    }

    // ---- uiFeatureFlags.kotFontSize (MerchantApp 9b685f4f8) -----------------------------------------

    @Test
    public void kotFontSizeLevelsMapToScale() {
        assertEquals(1f, ThermalKotRenderer.t6FontScale(null), 0f);
        assertEquals(1f, ThermalKotRenderer.t6FontScale(""), 0f);
        assertEquals(1f, ThermalKotRenderer.t6FontScale("1"), 0f);
        assertEquals(1.2f, ThermalKotRenderer.t6FontScale("2"), 0f);
        assertEquals(1.2f, ThermalKotRenderer.t6FontScale(" 2 "), 0f);
        assertEquals(1.4f, ThermalKotRenderer.t6FontScale("3"), 0f);
        // Anything else is the base size, never a guess.
        assertEquals(1f, ThermalKotRenderer.t6FontScale("4"), 0f);
        assertEquals(1f, ThermalKotRenderer.t6FontScale("0"), 0f);
        assertEquals(1f, ThermalKotRenderer.t6FontScale("big"), 0f);
        assertEquals(1f, ThermalKotRenderer.t6FontScale("2.0"), 0f);
    }

    /** Records which entry point ThermalKotRenderer used, and the scale it passed. */
    private static final class RecordingRaster implements com.magilhub.printnats.spi.ScaledKotBitmapRenderer {
        int plainCalls;
        int scaledCalls;
        float scale;

        @Override
        public byte[] render(List<KotLineDesc> lines, boolean is58mm) {
            plainCalls++;
            return "<<PLAIN>>".getBytes(LATIN1);
        }

        @Override
        public byte[] render(List<KotLineDesc> lines, boolean is58mm, float scale) {
            scaledCalls++;
            this.scale = scale;
            return "<<SCALED>>".getBytes(LATIN1);
        }
    }

    private static Receipt t6ReceiptWithFontSize(String kotFontSize) {
        JsonObject r = GSON.toJsonTree(t6Receipt()).getAsJsonObject();
        if (kotFontSize != null) r.addProperty("kotFontSize", kotFontSize);
        return GSON.fromJson(r, Receipt.class);
    }

    /** Flag missing, blank, "1" or junk: the plain call, i.e. the ticket as it printed before the flag. */
    @Test
    public void withoutKotFontSizeTheTicketPrintsAtTheBaseSize() {
        for (String cfg : new String[]{null, "", "1", "9", "large"}) {
            RecordingRaster raster = new RecordingRaster();
            RenderResult res = ThermalKotRenderer.render(t6ReceiptWithFontSize(cfg), "Tandoor", true, false, 0,
                    System.currentTimeMillis(), raster);
            assertEquals("kotFontSize=" + cfg, 1, raster.plainCalls);
            assertEquals("kotFontSize=" + cfg, 0, raster.scaledCalls);
            assertTrue(new String(res.bytes, LATIN1).endsWith("<<PLAIN>>" + CUT));
        }
    }

    @Test
    public void kotFontSizeTwoAndThreeScaleTheImage() {
        RecordingRaster two = new RecordingRaster();
        ThermalKotRenderer.render(t6ReceiptWithFontSize("2"), "Tandoor", true, false, 0, System.currentTimeMillis(), two);
        assertEquals(0, two.plainCalls);
        assertEquals(1, two.scaledCalls);
        assertEquals(1.2f, two.scale, 0f);

        RecordingRaster three = new RecordingRaster();
        ThermalKotRenderer.render(t6ReceiptWithFontSize("3"), "Tandoor", true, false, 0, System.currentTimeMillis(), three);
        assertEquals(1.4f, three.scale, 0f);
    }

    /** A host rasteriser that only knows the one-method interface still prints, at its own size. */
    @Test
    public void aPlainRasteriserIgnoresKotFontSize() {
        final byte[] image = "<<HOST>>".getBytes(LATIN1);
        RenderResult res = ThermalKotRenderer.render(t6ReceiptWithFontSize("3"), "Tandoor", true, false, 0,
                System.currentTimeMillis(), (lines, is58mm) -> image);
        assertTrue(new String(res.bytes, LATIN1).endsWith("<<HOST>>" + CUT));
    }

    /** The lines and the text-mode fallback do not depend on kotFontSize: firmware text has no such sizes. */
    @Test
    public void kotFontSizeLeavesTheTextFallbackAlone() {
        long now = System.currentTimeMillis();
        byte[] unset = ThermalKotRenderer.render(t6ReceiptWithFontSize(null), "Tandoor", true, false, 0, now).bytes;
        byte[] three = ThermalKotRenderer.render(t6ReceiptWithFontSize("3"), "Tandoor", true, false, 0, now).bytes;
        assertTrue(java.util.Arrays.equals(unset, three));
    }
}
