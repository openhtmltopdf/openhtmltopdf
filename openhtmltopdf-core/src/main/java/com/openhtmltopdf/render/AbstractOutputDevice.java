    /*
 * {{{ header & license
 * Copyright (c) 2006 Wisconsin Court System
 *
 * This program is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Lesser General Public License
 * as published by the Free Software Foundation; either version 2.1
 * of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this program; if not, write to the Free Software
 * Foundation, Inc., 59 Temple Place - Suite 330, Boston, MA 02111-1307, USA.
 * }}}
 */
package com.openhtmltopdf.render;

import com.openhtmltopdf.bidi.BidiReorderer;
import com.openhtmltopdf.bidi.BidiSplitter;
import com.openhtmltopdf.css.constants.CSSName;
import com.openhtmltopdf.css.constants.IdentValue;
import com.openhtmltopdf.css.parser.CSSPrimitiveValue;
import com.openhtmltopdf.css.parser.FSColor;
import com.openhtmltopdf.css.parser.FSRGBColor;
import com.openhtmltopdf.css.parser.PropertyValue;
import com.openhtmltopdf.css.style.BackgroundPosition;
import com.openhtmltopdf.css.style.BackgroundSize;
import com.openhtmltopdf.css.style.BoxShadow;
import com.openhtmltopdf.css.style.CalculatedStyle;
import com.openhtmltopdf.css.style.CalculatedStyle.BackgroundContainer;
import com.openhtmltopdf.css.style.CalculatedStyle.BackgroundImageType;
import com.openhtmltopdf.css.style.CssContext;
import com.openhtmltopdf.css.style.derived.BorderPropertySet;
import com.openhtmltopdf.css.style.derived.FSLinearGradient;
import com.openhtmltopdf.css.style.derived.FSRadialGradient;
import com.openhtmltopdf.css.style.derived.LengthValue;
import com.openhtmltopdf.css.value.FontSpecification;
import com.openhtmltopdf.extend.FSImage;
import com.openhtmltopdf.extend.OutputDevice;
import com.openhtmltopdf.layout.TextSpacing;
import com.openhtmltopdf.util.LogMessageId;
import com.openhtmltopdf.util.ThreadCtx;
import com.openhtmltopdf.util.XRLog;

import java.awt.*;
import java.awt.geom.Area;
import java.awt.geom.Path2D;
import java.util.Iterator;
import java.util.List;
import java.util.logging.Level;

/**
 * An abstract implementation of an {@link OutputDevice}.  It provides complete
 * implementations for many <code>OutputDevice</code> methods.
 */
public abstract class AbstractOutputDevice implements OutputDevice {

    private FontSpecification _fontSpec;

    protected abstract void drawLine(int x1, int y1, int x2, int y2);

    @Override
    public void drawText(RenderingContext c, InlineText inlineText) {
        drawText(c, inlineText, null);

        if (c.debugDrawFontMetrics()) {
            drawFontMetrics(c, inlineText);
        }
    }

    @Override
    public void drawTextShadows(RenderingContext c, InlineText inlineText) {
        List<BoxShadow> shadows = inlineText.getParent().getStyle().getTextShadows(c);
        // The first shadow is on top, so it is painted last.
        for (int i = shadows.size() - 1; i >= 0; i--) {
            drawText(c, inlineText, shadows.get(i));
        }
    }

    /**
     * Draws the text, or with shadow given, a copy of it moved by the shadow's offset
     * in the shadow's color.
     */
    private void drawText(RenderingContext c, InlineText inlineText, BoxShadow shadow) {
        InlineLayoutBox iB = inlineText.getParent();
        String text = inlineText.isEndsOnSoftHyphen() ? inlineText.getSubstring() + '-' : inlineText.getSubstring();

        if (isWordSeparatorNeeded(inlineText, text)) {
            text = text + ' ';
        }

        // We reorder text here for RTL.
        if (inlineText.getTextDirection() == BidiSplitter.RTL) {
        	BidiReorderer bidi = c.getBidiReorderer();
        	text = bidi.reorderRTLTextToLTR(text);
        }

        if (text != null && text.length() > 0) {
            setColor(shadow != null ? shadow.getColor() : iB.getStyle().getColor());
            setFontSpecification(iB.getStyle().getFontSpecification());
            setFont(iB.getStyle().getFSFont(c));
            JustificationInfo info = createSpacingInfo(inlineText);

            float dx = shadow != null ? shadow.getOffsetX() : 0;
            float dy = shadow != null ? shadow.getOffsetY() : 0;

            drawInlineTextString(c, inlineText, text,
                    iB.getAbsX() + inlineText.getX() + dx, iB.getAbsY() + iB.getBaseline() + dy, info);
        }
    }

    /**
     * Whether the text that ends a line before a forced break, or whose trailing
     * space was trimmed at a wrap, must be drawn with a space after it. Readers
     * that find words in the content stream rather than by the position of the
     * glyphs, as Adobe Reader does, otherwise join the last word of the line and
     * the first word of the next into one word (GH issue #97). The space is drawn
     * past the end of the line, where it shows nothing, and leaves layout alone.
     */
    private static boolean isWordSeparatorNeeded(InlineText inlineText, String text) {
        if (text.isEmpty() ||
            Character.isWhitespace(text.charAt(text.length() - 1)) ||
            inlineText.isEndsOnSoftHyphen() ||
            inlineText.getTextDirection() != BidiSplitter.LTR) {
            return false;
        }

        if (inlineText.isTrimmedTrailingSpace()) {
            return true;
        }

        LineBox line = inlineText.getParent().getLineBox();
        return line != null && line.isEndsOnNL() && line.findLastText() == inlineText;
    }

    /**
     * Draws the text of <code>inlineText</code>, in visual order and with the
     * hyphen a soft hyphen displays, in the current font.
     *
     * @param info the per-character adjustment, or null
     */
    protected void drawInlineTextString(RenderingContext c, InlineText inlineText, String text,
            float x, float y, JustificationInfo info) {
        if (info != null) {
            c.getTextRenderer().drawString(c.getOutputDevice(), text, x, y, info);
        } else {
            c.getTextRenderer().drawString(c.getOutputDevice(), text, x, y);
        }
    }

    /**
     * The per-character adjustment to draw this text with, or null when the text
     * needs no adjustment at all.
     *
     * <p>Letter-spacing and word-spacing come from the style and were already
     * accounted for when the text was measured. Justification, if any, was
     * calculated on top of those widths, so the three simply add up.
     */
    private static JustificationInfo createSpacingInfo(InlineText inlineText) {
        TextSpacing spacing = inlineText.getTextSpacing();

        JustificationInfo justification = inlineText.getParent().getStyle().isTextJustify() ?
                inlineText.getParent().getLineBox().getJustificationInfo() : null;

        if (spacing.isNone() && justification == null) {
            return null;
        }

        JustificationInfo result = new JustificationInfo();

        result.setNonSpaceAdjust(spacing.getLetterSpacing() +
                (justification != null ? justification.getNonSpaceAdjust() : 0f));
        result.setSpaceAdjust(spacing.extraForSeparator() +
                (justification != null ? justification.getSpaceAdjust() : 0f));

        return result;
    }

    private void drawFontMetrics(RenderingContext c, InlineText inlineText) {
        InlineLayoutBox iB = inlineText.getParent();
        String text = inlineText.getSubstring();

        setColor(new FSRGBColor(0xFF, 0x33, 0xFF));

        FSFontMetrics fm = iB.getStyle().getFSFontMetrics(null);
        int width = c.getTextRenderer().getWidth(
                c.getFontContext(),
                iB.getStyle().getFSFont(c), text, inlineText.getTextDirection());
        int x = iB.getAbsX() + inlineText.getX();
        int y = iB.getAbsY() + iB.getBaseline();

        drawLine(x, y, x + width, y);

        y += (int) Math.ceil(fm.getDescent());
        drawLine(x, y, x + width, y);

        y -= (int) Math.ceil(fm.getDescent());
        y -= (int) Math.ceil(fm.getAscent());
        drawLine(x, y, x + width, y);
    }

    @Override
    public void drawTextDecoration(
            RenderingContext c, InlineLayoutBox iB, TextDecoration decoration) {
        FSColor decorationColor = decoration.getColor();
        setColor(decorationColor != null ? decorationColor : iB.getStyle().getColor());

        Rectangle edge = iB.getContentAreaEdge(iB.getAbsX(), iB.getAbsY(), c);

        drawDecorationLine(c, decoration, edge.x, iB.getAbsY() + decoration.getOffset(), edge.width);
    }

    // Dots, dashes or half waves per decoration line; a wider line is drawn solid.
    // A line across a page has a few hundred.
    private static final int MAX_DECORATION_SEGMENTS = 10_000;

    /**
     * Draws a line of text-decoration in its style, from x along width, with its top
     * at y.
     */
    private void drawDecorationLine(RenderingContext c, TextDecoration decoration, int x, int y, int width) {
        int t = Math.max(1, decoration.getThickness());
        IdentValue style = decoration.getStyle();

        if (style == IdentValue.DOUBLE) {
            // Two lines with a gap as wide as one between them.
            fillRect(x, y, width, t);
            fillRect(x, y + 2 * t, width, t);
        } else if (style == IdentValue.DOTTED || style == IdentValue.DASHED) {
            // In long: five times a huge thickness overflows an int.
            long on = style == IdentValue.DOTTED ? t : 3L * t;
            long period = style == IdentValue.DOTTED ? 2L * t : 5L * t;
            if (width / period >= MAX_DECORATION_SEGMENTS) {
                fillRect(x, y, width, t);
                return;
            }
            for (long pos = 0; pos < width; pos += period) {
                fillRect((int) (x + pos), y, (int) Math.min(on, width - pos), t);
            }
        } else if (style == IdentValue.WAVY) {
            // Waves about as big as Chrome's: per unit of the thickness, at least one
            // pixel, half a wave 5.5 long and 6 high from crest to trough.
            float unit = Math.max(t, c.getDotsPerPixel());
            float half = 5.5f * unit;
            if (width / half >= MAX_DECORATION_SEGMENTS) {
                // Also keeps pos below where adding half to it no longer changes it.
                fillRect(x, y, width, t);
                return;
            }
            float amplitude = 3f * unit;
            float mid = y + t / 2f;
            java.awt.geom.GeneralPath path = new java.awt.geom.GeneralPath();
            path.moveTo(x, mid);
            boolean up = true;
            for (float pos = 0; pos < width; pos += half) {
                float end = Math.min(pos + half, width);
                path.quadTo(x + (pos + end) / 2, mid + (up ? -2 * amplitude : 2 * amplitude), x + end, mid);
                up = !up;
            }
            java.awt.Stroke oldStroke = getStroke();
            setStroke(new java.awt.BasicStroke(t));
            draw(path);
            setStroke(oldStroke);
        } else {
            fillRect(x, y, width, t);
        }
    }

    @Override
    public void drawTextDecoration(RenderingContext c, LineBox lineBox) {
        Box parent = lineBox.getParent();
        List<TextDecoration> decorations = lineBox.getTextDecorations();
        for (Iterator<TextDecoration> i = decorations.iterator(); i.hasNext(); ) {
            TextDecoration textDecoration = i.next();
            FSColor decorationColor = textDecoration.getColor();
            setColor(decorationColor != null ? decorationColor : lineBox.getStyle().getColor());
            if (parent.getStyle().isIdent(
                    CSSName.FS_TEXT_DECORATION_EXTENT, IdentValue.BLOCK)) {
                drawDecorationLine(c, textDecoration,
                    lineBox.getAbsX(),
                    lineBox.getAbsY() + textDecoration.getOffset(),
                    parent.getAbsX() + parent.getTx() + parent.getContentWidth() - lineBox.getAbsX());
            } else {
                drawDecorationLine(c, textDecoration,
                    lineBox.getAbsX(), lineBox.getAbsY() + textDecoration.getOffset(),
                    lineBox.getContentWidth());
            }
        }
    }

    @Override
    public void drawDebugOutline(RenderingContext c, Box box, FSColor color) {
        setColor(color);
        Rectangle rect = box.getMarginEdge(box.getAbsX(), box.getAbsY(), c, 0, 0);
        rect.height -= 1;
        rect.width -= 1;
        drawRect(rect.x, rect.y, rect.width, rect.height);
    }

    @Override
    public void paintCollapsedBorder(
            RenderingContext c, BorderPropertySet border, Rectangle bounds, int side) {
        BorderPainter.paint(bounds, side, border, c, 0, false);
    }

    @Override
    public void paintBorder(RenderingContext c, Box box) {
        if (! box.getStyle().isVisible(c, box)) {
            return;
        }

        Rectangle borderBounds = box.getPaintingBorderEdge(c);

        BorderPainter.paint(borderBounds, box.getBorderSides(), box.getBorder(c), c, 0, true);
    }

    @Override
    public void paintBorder(RenderingContext c, CalculatedStyle style, Rectangle edge, int sides) {
        BorderPainter.paint(edge, sides, style.getBorder(c), c, 0, true);
    }

    private FSImage getBackgroundImage(PropertyValue bgImage, RenderingContext c) {
        if (bgImage.getIdentValue() != IdentValue.NONE) {
            String uri = bgImage.getStringValue();

            try {
                return c.getUac().getImageResource(uri).getImage();
            } catch (Exception ex) {
                XRLog.log(Level.WARNING, LogMessageId.LogMessageId1Param.EXCEPTION_FAILED_TO_LOAD_BACKGROUND_IMAGE_AT_URI, uri, ex);
            }
        }

        return null;
    }

    @Override
    public void paintBackground(
            RenderingContext c, CalculatedStyle style,
            Rectangle bounds, Rectangle bgImageContainer, BorderPropertySet border) {
        paintBackground0(c, style, bounds, bgImageContainer, border);
    }

    @Override
    public void paintBackground(RenderingContext c, Box box) {
        if (! box.getStyle().isVisible(c, box)) {
            return;
        }

        Rectangle backgroundBounds = box.getPaintingBorderEdge(c);
        BorderPropertySet border = box.getStyle().getBorder(c);
        paintBackground0(c, box.getStyle(), backgroundBounds, backgroundBounds, border);
    }

    @Override
    public void paintBoxShadow(RenderingContext c, Box box) {
        if (! box.getStyle().isVisible(c, box)) {
            return;
        }

        List<BoxShadow> shadows = box.getStyle().getBoxShadows(c);

        if (shadows.isEmpty()) {
            return;
        }

        Rectangle borderEdge = box.getPaintingBorderEdge(c);
        BorderPropertySet border = box.getStyle().getBorder(c);
        Shape borderBox = BorderPainter.generateBorderBounds(borderEdge, border, false);

        // Shadows are painted first-on-top, so paint them back to front.
        for (int i = shadows.size() - 1; i >= 0; i--) {
            BoxShadow shadow = shadows.get(i);

            if (shadow.isInset()) {
                // Inset shadows are painted inside the box, above the background. Not yet supported.
                continue;
            }

            int spread = Math.round(shadow.getSpreadRadius());
            Rectangle shadowBounds = new Rectangle(
                    borderEdge.x + Math.round(shadow.getOffsetX()) - spread,
                    borderEdge.y + Math.round(shadow.getOffsetY()) - spread,
                    borderEdge.width + 2 * spread,
                    borderEdge.height + 2 * spread);

            if (shadowBounds.isEmpty()) {
                continue;
            }

            BorderPropertySet shadowBorder = border.withSpreadRadii(borderEdge, spread);

            // Everything the shadow covers.
            Rectangle shadowExtent = new Rectangle(shadowBounds);
            boolean blurred = shadow.getBlurRadius() > 0;
            if (blurred) {
                int reach = (int) Math.ceil(BlurredShadow.reach(shadow.getBlurRadius())) + 1;
                shadowExtent.grow(reach, reach);
            }

            // An outer shadow is only visible outside the border box. With the even-odd rule,
            // a rectangle enclosing both shapes plus the border box clips to everything outside it.
            Path2D outsideBorderBox = new Path2D.Float(Path2D.WIND_EVEN_ODD);
            outsideBorderBox.append(shadowExtent.union(borderEdge), false);
            outsideBorderBox.append(borderBox, false);

            pushClip(outsideBorderBox);
            if (blurred) {
                drawBlurredShadow(new BlurredShadow(shadowBounds, shadowBorder, shadow.getBlurRadius()),
                        shadowBounds.x, shadowBounds.y, shadow.getColor());
            } else {
                setColor(shadow.getColor());
                fill(BorderPainter.generateBorderBounds(shadowBounds, shadowBorder, false));
            }
            popClip();
        }
    }

    private void paintBackground0(
            RenderingContext c, CalculatedStyle style,
            Rectangle backgroundBounds, Rectangle bgImageContainer,
            BorderPropertySet border) {

        if (!style.isHasBackground()) {
            return;
        }

        FSColor backgroundColor = style.getBackgroundColor();
        List<BackgroundContainer> bgImages = style.getBackgroundImages();

        Shape borderBoundsShape = BorderPainter.generateBorderBounds(backgroundBounds, border, true);

        // FIXME for issue 396 - generating an Area for a shape with curves is very very slow and
        // memory intensive. However, not generating an area for simple squares breaks many tests.
        // Therefore, for now, we just don't use an area if there are border radii present.
        Area borderBounds = border.hasBorderRadius() && c.isFastRenderer() ? null : new Area(borderBoundsShape);

        if (style.isHasBackgroundImage()) {
        	pushClip(borderBounds != null ? borderBounds : borderBoundsShape);
        }

        if (backgroundColor != null && backgroundColor != FSRGBColor.TRANSPARENT) {
            setColor(backgroundColor);
            fill(borderBounds != null ? borderBounds : borderBoundsShape);
        }

        for (BackgroundContainer bgImage : bgImages) {
            if (bgImage.type == BackgroundImageType.GRADIENT && !bgImage.backgroundSize.isBothAuto()) {
                drawSizedGradient(c, style, backgroundBounds, bgImageContainer, border, bgImage);
            } else if (bgImage.type == BackgroundImageType.GRADIENT) {
                FSLinearGradient backgroundLinearGradient =
                        style.getLinearGradient(bgImage.imageGradientOrNone, c, (int) (bgImageContainer.width - border.width()), (int) (bgImageContainer.height - border.height()));

                FSRadialGradient backgroundRadialGradient =
                        style.getRadialGradient(bgImage.imageGradientOrNone, c, (int) (bgImageContainer.width - border.width()), (int) (bgImageContainer.height - border.height()));

                if (backgroundLinearGradient != null || backgroundRadialGradient != null) {
                    Dimension xyoff = calcInitialXYOff(bgImage, bgImageContainer, border, style, c);

                    int xoff = xyoff.width;
                    int yoff = xyoff.height;

                    Rectangle bounds = new Rectangle(xoff, yoff, bgImageContainer.width, bgImageContainer.height);
                    if (backgroundLinearGradient != null) {
                        if (backgroundLinearGradient.isDrawable()) {
                            drawLinearGradient(backgroundLinearGradient, bounds);
                        }
                    } else if (backgroundRadialGradient.isDrawable()) {
                        drawRadialGradient(backgroundRadialGradient, bounds);
                    }
                }
            } else if (bgImage.type == BackgroundImageType.NONE) {
                // Do nothing...
            } else {
                assert bgImage.type == BackgroundImageType.URI;

                FSImage backgroundImage = style.applyImageOrientation(
                        getBackgroundImage(bgImage.imageGradientOrNone, c));

                // If the image width or height is zero, then there's nothing to draw.
                // Also prevents infinte loop when trying to tile an image with zero size.
                if (backgroundImage != null && backgroundImage.getHeight() != 0 && backgroundImage.getWidth() != 0) {
                    drawBgImage(c, style, backgroundBounds, bgImageContainer, border, backgroundImage, bgImage);
                }
            }
        }

        if (style.isHasBackgroundImage()) {
        	popClip();
        }
    }

    /**
     * Draws a gradient that <code>background-size</code> makes smaller or larger than the box:
     * a tile that is placed and repeated as an image of that size.
     */
    private void drawSizedGradient(
            RenderingContext c, CalculatedStyle style, Rectangle backgroundBounds, Rectangle bgImageContainer,
            BorderPropertySet border, BackgroundContainer bgImage) {

        int areaWidth = (int) (bgImageContainer.width - border.width());
        int areaHeight = (int) (bgImageContainer.height - border.height());
        int width = areaWidth;
        int height = areaHeight;

        BackgroundSize size = bgImage.backgroundSize;
        // A gradient has no size or proportions of its own, so auto, contain and cover are
        // all the size of the area.
        if (!size.isContain() && !size.isCover()) {
            int sizeWidth = calcBackgroundSizeLength(c, style, size.getWidth(), areaWidth);
            int sizeHeight = calcBackgroundSizeLength(c, style, size.getHeight(), areaHeight);
            width = sizeWidth == -1 ? areaWidth : sizeWidth;
            height = sizeHeight == -1 ? areaHeight : sizeHeight;
        }

        if (width < 1 || height < 1) {
            return;
        }

        FSLinearGradient linear = style.getLinearGradient(bgImage.imageGradientOrNone, c, width, height);
        FSRadialGradient radial = style.getRadialGradient(bgImage.imageGradientOrNone, c, width, height);
        if (linear != null ? !linear.isDrawable() : radial == null || !radial.isDrawable()) {
            return;
        }

        Dimension xyoff = calcInitialXYOff(bgImage, bgImageContainer, border, style, c);
        BackgroundPosition position = bgImage.backgroundPosition;
        int left = xyoff.width + calcOffset(c, style, position.getHorizontal(), areaWidth, width);
        int top = xyoff.height + calcOffset(c, style, position.getVertical(), areaHeight, height);
        int right = left + width;
        int bottom = top + height;

        if (style.isHorizontalBackgroundRepeat(bgImage.backgroundRepeat)) {
            left = adjustTo(backgroundBounds.x, left, width);
            right = backgroundBounds.x + backgroundBounds.width;
        }
        if (style.isVerticalBackgroundRepeat(bgImage.backgroundRepeat)) {
            top = adjustTo(backgroundBounds.y, top, height);
            bottom = backgroundBounds.y + backgroundBounds.height;
        }

        long across = tileCount(left, right, width);
        // Every tile has a shading of its own, which takes many times the room of an image's.
        if (isTooManyTiles(across * GRADIENT_TILE_COST, tileCount(top, bottom, height))) {
            return;
        }

        for (int x = left; x < right; x += width) {
            for (int y = top; y < bottom; y += height) {
                Rectangle tile = new Rectangle(x, y, width, height);
                if (!tile.intersects(backgroundBounds)) {
                    continue;
                }
                pushClip(tile);
                if (linear != null) {
                    drawLinearGradient(linear, tile);
                } else {
                    drawRadialGradient(radial, tile);
                }
                popClip();
            }
        }
    }

    private static final int GRADIENT_TILE_COST = 10;

    private Dimension calcInitialXYOff(
            BackgroundContainer bgImage,
            Rectangle bgImageContainer,
            BorderPropertySet border,
            CalculatedStyle style,
            RenderingContext c) {

        Rectangle localBGImageContainer = bgImageContainer;

        int xoff = localBGImageContainer.x;
        int yoff = localBGImageContainer.y;

        if (border != null) {
            xoff += (int) border.left();
            yoff += (int) border.top();
        }

        return new Dimension(xoff, yoff);
    }

    private void drawBgImage(
            RenderingContext c,
            CalculatedStyle style,
            Rectangle backgroundBounds,
            Rectangle bgImageContainer,
            BorderPropertySet border,
            FSImage backgroundImage,
            BackgroundContainer bgImage) {

        Dimension xyoff = calcInitialXYOff(bgImage, bgImageContainer, border, style, c);

        int xoff = xyoff.width;
        int yoff = xyoff.height;

        Rectangle localBGImageContainer = bgImageContainer;

        if (backgroundImage instanceof FSSVGImage) {
            // An SVG written in percentages, or with no width and height at all, has no size
            // of its own. CSS then gives it the default object size, which for a background is
            // the area it is painted into. background-size, applied just below, still wins.
            ((FSSVGImage) backgroundImage).sizeToDefaultObjectSize(
                    localBGImageContainer.width, localBGImageContainer.height);
        }

        scaleBackgroundImage(c, style, localBGImageContainer, backgroundImage, bgImage);

        float imageWidth = backgroundImage.getWidth();
        float imageHeight = backgroundImage.getHeight();

        // background-size can scale the image to nothing (0px, or a size below one
        // device unit). There is nothing to draw then, and tiling would step by 0.
        if (imageWidth < 1 || imageHeight < 1) {
            return;
        }

        BackgroundPosition position = bgImage.backgroundPosition;

        xoff += calcOffset(c, style, position.getHorizontal(), localBGImageContainer.width, imageWidth);
        yoff += calcOffset(c, style, position.getVertical(), localBGImageContainer.height, imageHeight);

        boolean hrepeat = style.isHorizontalBackgroundRepeat(bgImage.backgroundRepeat);
        boolean vrepeat = style.isVerticalBackgroundRepeat(bgImage.backgroundRepeat);

        if (!hrepeat && !vrepeat) {
            Rectangle imageBounds = new Rectangle(xoff, yoff, (int) imageWidth, (int) imageHeight);
            if (imageBounds.intersects(backgroundBounds)) {
                drawImage(backgroundImage, xoff, yoff, style.isImageRenderingInterpolate());
            }
        } else if (hrepeat && vrepeat) {
            paintTiles(backgroundImage, adjustTo(backgroundBounds.x, xoff, (int) imageWidth),
                    adjustTo(backgroundBounds.y, yoff, (int) imageHeight), backgroundBounds.x + backgroundBounds.width,
                    backgroundBounds.y + backgroundBounds.height, style.isImageRenderingInterpolate());
        } else if (hrepeat) {
            xoff = adjustTo(backgroundBounds.x, xoff, (int) imageWidth);
            Rectangle imageBounds = new Rectangle(xoff, yoff, (int) imageWidth, (int) imageHeight);
            if (imageBounds.intersects(backgroundBounds)) {
                paintHorizontalBand(backgroundImage, xoff, yoff, backgroundBounds.x + backgroundBounds.width,
                        style.isImageRenderingInterpolate());
            }
        } else if (vrepeat) {
            yoff = adjustTo(backgroundBounds.y, yoff, (int) imageHeight);
            Rectangle imageBounds = new Rectangle(xoff, yoff, (int) imageWidth, (int) imageHeight);
            if (imageBounds.intersects(backgroundBounds)) {
                paintVerticalBand(backgroundImage, xoff, yoff, backgroundBounds.y + backgroundBounds.height,
                        style.isImageRenderingInterpolate());
            }
        }
    }

    /**
     * The tile position at or before {@code target} on the grid through {@code current}
     * with step {@code imageDim}.
     */
    private int adjustTo(int target, int current, int imageDim) {
        long offset = Math.floorMod((long) current - target, (long) imageDim);
        return (int) (offset == 0 ? target : target - imageDim + offset);
    }

    /**
     * The most tiles one repeated background image is drawn as. Each tile is a draw
     * call (and in PDF a few bytes of content), so an image scaled to a tiny size over
     * a large box would otherwise take time and memory without bound. 4px tiles over a
     * whole A4 page are about 56,000.
     */
    private static long maxBackgroundTiles() {
        return ThreadCtx.limits().getMaxBackgroundTiles();
    }

    private static boolean isTooManyTiles(long across, long down) {
        long max = maxBackgroundTiles();
        // Divided rather than multiplied: a count of over 3 billion each way would overflow.
        if (across > 0 && down > max / across) {
            XRLog.log(Level.WARNING, LogMessageId.LogMessageId2Param.GENERAL_BACKGROUND_TILES_LIMIT,
                    across > Long.MAX_VALUE / down ? Long.MAX_VALUE : across * down, max);
            return true;
        }
        return false;
    }

    private static long tileCount(int from, int to, int step) {
        return to <= from ? 0 : ((long) to - from + step - 1) / step;
    }

    private void paintTiles(FSImage image, int left, int top, int right, int bottom, boolean interpolate) {
        int width = image.getWidth();
        int height = image.getHeight();

        if (isTooManyTiles(tileCount(left, right, width), tileCount(top, bottom, height))) {
            return;
        }

        for (int x = left; x < right; x+= width) {
            for (int y = top; y < bottom; y+= height) {
                drawImage(image, x, y, interpolate);
            }
        }
    }

    private void paintVerticalBand(FSImage image, int left, int top, int bottom, boolean interpolate) {
        int height = image.getHeight();

        if (isTooManyTiles(1, tileCount(top, bottom, height))) {
            return;
        }

        for (int y = top; y < bottom; y+= height) {
            drawImage(image, left, y, interpolate);
        }
    }

    private void paintHorizontalBand(FSImage image, int left, int top, int right, boolean interpolate) {
        int width = image.getWidth();

        if (isTooManyTiles(tileCount(left, right, width), 1)) {
            return;
        }

        for (int x = left; x < right; x+= width) {
            drawImage(image, x, top, interpolate);
        }
    }

    private int calcOffset(CssContext c, CalculatedStyle style, PropertyValue value, float boundsDim, float imageDim) {
        if (value.getPrimitiveType() == CSSPrimitiveValue.CSS_PERCENTAGE) {
            float percent = value.getFloatValue() / 100.0f;
            return Math.round(boundsDim*percent - imageDim*percent);
        } else { /* it's a <length>, or a calc() whose percentages are of the free space */
            return (int)LengthValue.calcFloatProportionalValue(
                    style,
                    CSSName.BACKGROUND_POSITION,
                    value.getCssText(),
                    value.getFloatValue(),
                    value.getPrimitiveType(),
                    boundsDim - imageDim,
                    c);
        }
    }

    private void scaleBackgroundImage(CssContext c, CalculatedStyle style, Rectangle backgroundContainer, FSImage image, BackgroundContainer bgImage) {
        BackgroundSize backgroundSize = bgImage.backgroundSize;

        if (! backgroundSize.isBothAuto()) {
            if (backgroundSize.isCover() || backgroundSize.isContain()) {
                int testHeight = (int)((double)image.getHeight() * backgroundContainer.width / image.getWidth());
                if (backgroundSize.isContain()) {
                    if (testHeight > backgroundContainer.height) {
                        image.scale(-1, backgroundContainer.height);
                    } else {
                        image.scale(backgroundContainer.width, -1);
                    }
                } else if (backgroundSize.isCover()) {
                    if (testHeight > backgroundContainer.height) {
                        image.scale(backgroundContainer.width, -1);
                    } else {
                        image.scale(-1, backgroundContainer.height);
                    }
                }
            } else {
                int scaledWidth = calcBackgroundSizeLength(c, style, backgroundSize.getWidth(), backgroundContainer.width);
                int scaledHeight = calcBackgroundSizeLength(c, style, backgroundSize.getHeight(), backgroundContainer.height);

                image.scale(scaledWidth, scaledHeight);
            }
        }
    }

    private int calcBackgroundSizeLength(CssContext c, CalculatedStyle style, PropertyValue value, float boundsDim) {
        if (value.getPrimitiveType() == CSSPrimitiveValue.CSS_IDENT) { // 'auto'
            return -1;
        } else if (value.getPrimitiveType() == CSSPrimitiveValue.CSS_PERCENTAGE) {
            float percent = value.getFloatValue() / 100.0f;
            return Math.round(boundsDim*percent);
        } else {
            return (int)LengthValue.calcFloatProportionalValue(
                    style,
                    CSSName.BACKGROUND_SIZE,
                    value.getCssText(),
                    value.getFloatValue(),
                    value.getPrimitiveType(),
                    0,
                    c);
        }
    }

    /**
     * Gets the FontSpecification for this AbstractOutputDevice.
     *
     * @return current FontSpecification.
     */
    public FontSpecification getFontSpecification() {
	return _fontSpec;
    }

    /**
     * Sets the FontSpecification for this AbstractOutputDevice.
     *
     * @param fs current FontSpecification.
     */
    public void setFontSpecification(FontSpecification fs) {
	_fontSpec = fs;
    }

    @Override
    public boolean isPDF() {
        return false;
    }
}
