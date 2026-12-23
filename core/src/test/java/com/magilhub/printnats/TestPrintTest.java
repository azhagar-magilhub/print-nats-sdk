package com.magilhub.printnats;

import com.magilhub.printnats.queue.PrintOutcome;
import com.magilhub.printnats.queue.PrintResult;
import com.magilhub.printnats.queue.PrinterConfig;
import com.magilhub.printnats.render.StarDotImpactEncoder;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Test print = MerchantApp's plain test page (TTN-895), not a KOT-style ticket. */
public class TestPrintTest {
    private static byte[] cat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] p : parts) out.write(p, 0, p.length);
        return out.toByteArray();
    }

    private static byte[] ascii(String s) {
        return s.getBytes(Charset.forName("US-ASCII"));
    }

    /**
     * PrintUtil.getTestAsyncEscPosPrinter: reset(); printText("TEST PRINT\n\n\n\n\n\n", TEXT_SIZE_DOUBLE_WIDTH);
     * feedPaper(4); cutPaper(). printText writes the charset command (ESC t 6) and then every style, because none
     * was set yet: size, double strike off, underline off, weight normal, colour black, reverse off.
     */
    @Test
    public void thermalTestPrintIsThePlainTestPrintPageSentDirectly() {
        final List<byte[]> sent = new ArrayList<>();
        PrintNats sdk = PrintNats.builder().transport((p, data) -> {
            sent.add(data);
            return PrintResult.success();
        }).build();
        PrinterConfig p = new PrinterConfig();
        p.id = "P1#receipt";
        p.name = "Counter";
        p.address = "192.168.1.7";
        PrintResult r = sdk.testPrint(p);
        assertEquals(PrintOutcome.SUCCESS, r.outcome);
        assertEquals(1, sent.size());
        byte[] expected = cat(
                new byte[]{0x1B, 0x40},                       // reset
                new byte[]{0x1B, 0x74, 0x06},                 // charset windows-1252
                new byte[]{0x1D, 0x21, 0x10},                 // double width
                new byte[]{0x1B, 0x47, 0x00},                 // double strike off
                new byte[]{0x1B, 0x2D, 0x00},                 // underline off
                new byte[]{0x1B, 0x45, 0x00},                 // weight normal
                new byte[]{0x1B, 0x72, 0x00},                 // colour black
                new byte[]{0x1D, 0x42, 0x00},                 // reverse off
                ascii("TEST PRINT\n\n\n\n\n\n"),
                new byte[]{0x1B, 0x4A, 0x04},                 // feedPaper(4)
                new byte[]{0x1D, 0x56, 0x01});                // cutPaper
        assertArrayEquals(expected, sent.get(0));
        String text = new String(sent.get(0), Charset.forName("windows-1252"));
        assertFalse(text, text.toUpperCase(java.util.Locale.ROOT).contains("PRINTER TEST OK"));
        assertFalse("no printer name / address lines", text.contains("Counter") || text.contains("192.168.1.7"));
        assertTrue("not queued", sdk.failedJobs().isEmpty());
        sdk.stop();
    }

    /**
     * StarPrintUtil.printStarTestPrint: appendCodePage(CP998); beginDocument(); appendAlignment(Center);
     * appendMultiple(2, 2); appendInvert("\nTest Print "); appendMultiple(2, 2); appendCutPaper(PartialCutWithFeed);
     * endDocument() — here through the raw StarDotImpact encoder.
     */
    @Test
    public void starTestPrintIsTheInvertedTestPrintPage() {
        final List<byte[]> sent = new ArrayList<>();
        PrintNats sdk = PrintNats.builder().starEncoder(new StarDotImpactEncoder()).transport((p, data) -> {
            sent.add(data);
            return PrintResult.success();
        }).build();
        PrinterConfig p = new PrinterConfig();
        p.id = "S1#receipt";
        p.name = "Star";
        p.address = "192.168.1.8";
        p.isStar = true;
        PrintResult r = sdk.testPrint(p);
        assertEquals(PrintOutcome.SUCCESS, r.outcome);
        assertEquals(1, sent.size());

        StarDotImpactEncoder.Sink b = new StarDotImpactEncoder.Sink();
        b.appendCodePage(com.magilhub.printnats.render.StarSink.CodePage.CP998);
        b.beginDocument();
        b.appendAlignment(com.magilhub.printnats.render.StarSink.Align.Center);
        b.appendMultiple(2, 2);
        b.appendInvert(ascii("\nTest Print "));
        b.appendMultiple(2, 2);
        b.appendCutPaper(com.magilhub.printnats.render.StarSink.Cut.PartialCutWithFeed);
        b.endDocument();
        assertArrayEquals(b.bytes(), sent.get(0));
        String text = new String(sent.get(0), Charset.forName("US-ASCII"));
        assertTrue(text, text.contains("\nTest Print "));
        assertFalse(text, text.contains("Printer test OK"));
        sdk.stop();
    }

    @Test
    public void starTestPrintWithoutAStarEncoderIsAFaultNotACrash() {
        final List<byte[]> sent = new ArrayList<>();
        PrintNats sdk = PrintNats.builder().transport((p, data) -> {
            sent.add(data);
            return PrintResult.success();
        }).build();
        PrinterConfig p = new PrinterConfig();
        p.id = "S1#receipt";
        p.address = "192.168.1.8";
        p.isStar = true;
        assertEquals(PrintOutcome.FAULT, sdk.testPrint(p).outcome);
        assertTrue(sent.isEmpty());
        sdk.stop();
    }
}
