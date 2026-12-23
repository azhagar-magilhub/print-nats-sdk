package com.magilhub.printnats.spi;

import com.magilhub.printnats.render.KotLineDesc;

import java.util.List;

/**
 * A {@link KotBitmapRenderer} that can draw the Template 6 ticket at a font scale —
 * {@code uiFeatureFlags.kotFontSize} 1 | 2 | 3 = 1x / 1.2x / 1.4x (MerchantApp {@code PrintUtil.t6FontScale},
 * {@code 9b685f4f8}). The whole ticket scales together: header, date lines, items, modifiers, dividers.
 *
 * <p>A separate interface, not a new method on {@link KotBitmapRenderer}, so a host's own one-method
 * rasteriser keeps compiling; {@code ThermalKotRenderer} calls {@link #render(List, boolean, float)} when the
 * configured renderer implements this and the plain {@link KotBitmapRenderer#render(List, boolean)} otherwise.
 */
public interface ScaledKotBitmapRenderer extends KotBitmapRenderer {
    /**
     * @param lines  the ticket, roles in {@link KotLineDesc#size}
     * @param is58mm 58 mm paper (432 px) instead of 80 mm (576 px)
     * @param scale  font scale; 1 = the base sizes, exactly what {@link #render(List, boolean)} draws
     * @return the ESC/POS image command stream to write as-is, or {@code null} to fall back to text mode
     */
    byte[] render(List<KotLineDesc> lines, boolean is58mm, float scale);
}
