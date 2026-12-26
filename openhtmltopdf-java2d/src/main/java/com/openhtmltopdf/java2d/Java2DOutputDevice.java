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
package com.openhtmltopdf.java2d;

import com.openhtmltopdf.bidi.BidiReorderer;
import com.openhtmltopdf.css.parser.FSColor;
import com.openhtmltopdf.css.parser.FSRGBColor;
import com.openhtmltopdf.css.style.derived.FSLinearGradient;
import com.openhtmltopdf.css.style.derived.FSRadialGradient;
import com.openhtmltopdf.css.style.derived.FSLinearGradient.StopPoint;
import com.openhtmltopdf.extend.FSImage;
import com.openhtmltopdf.extend.OutputDevice;
import com.openhtmltopdf.extend.OutputDeviceGraphicsDrawer;
import com.openhtmltopdf.extend.ReplacedElement;
import com.openhtmltopdf.extend.StructureType;
import com.openhtmltopdf.java2d.api.Java2DRendererBuilder;
import com.openhtmltopdf.java2d.image.AWTFSImage;
import com.openhtmltopdf.java2d.image.FittedImageReplacedElement;
import com.openhtmltopdf.java2d.image.ImageReplacedElement;
import com.openhtmltopdf.render.*;
import com.openhtmltopdf.util.ThreadCtx;

import java.awt.*;
import java.awt.RenderingHints.Key;
import java.awt.geom.AffineTransform;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

public class Java2DOutputDevice extends AbstractOutputDevice implements OutputDevice {
    private Deque<Shape> _clipStack = new ArrayDeque<>();
    private Deque<AffineTransform> _transformStack = new ArrayDeque<>();

    /**
     * An open opacity group: the image its content is painted into, where that image
     * goes on the device, and the graphics and stacks to go back to. The image is null
     * for a group that has no area to paint in, and for one painted without an image
     * (then {@code outerComposite} is the composite to restore).
     */
    private static class OpacityGroup {
        private final Graphics2D outer;
        private final Deque<Shape> outerClips;
        private final Deque<AffineTransform> outerTransforms;
        private final BufferedImage image;
        private final Rectangle deviceBounds;
        private final float opacity;
        private final Composite outerComposite;

        private OpacityGroup(Graphics2D outer, Deque<Shape> outerClips, Deque<AffineTransform> outerTransforms,
                BufferedImage image, Rectangle deviceBounds, float opacity, Composite outerComposite) {
            this.outer = outer;
            this.outerClips = outerClips;
            this.outerTransforms = outerTransforms;
            this.image = image;
            this.deviceBounds = deviceBounds;
            this.opacity = opacity;
            this.outerComposite = outerComposite;
        }
    }

    /**
     * The most pixels the images of all open opacity groups may hold together, about
     * 128 MB. Nested groups each hold an image of the clip's size until they close, so
     * deep nesting would otherwise take memory without bound. A group beyond the budget
     * is painted straight onto its parent at its opacity: overlapping content inside it
     * then shows through itself, but nothing is lost.
     */
    private static long maxOpacityGroupPixels() {
        return ThreadCtx.limits().getMaxOpacityGroupPixels();
    }

    private final Deque<OpacityGroup> _opacityGroups = new ArrayDeque<>();
    private long _opacityGroupPixels;

    private Graphics2D _graphics;
    private Java2DFont _font;

    public Java2DOutputDevice(Graphics2D layoutGraphics) {
    	this._graphics = layoutGraphics;
    }

    @Override
    @Deprecated
    public void drawSelection(RenderingContext c, InlineText inlineText) {
    }

    @Override
    public void drawBorderLine(
            Shape bounds, int side, int lineWidth, boolean solid) {
        draw(bounds);
    }

    @Override
    public void paintReplacedElement(RenderingContext c, BlockBox box) {
        ReplacedElement replaced = box.getReplacedElement();
        if (replaced instanceof FittedImageReplacedElement) {
            ((FittedImageReplacedElement) replaced).paint(_graphics, c, box);
        } else if (replaced instanceof ImageReplacedElement) {
            Image image = ((ImageReplacedElement)replaced).getImage();
            
            Point location = replaced.getLocation();
            _graphics.drawImage(
                    image, (int)location.getX(), (int)location.getY(), null);
		} else if (replaced instanceof Java2DRendererBuilder.Graphics2DPaintingReplacedElement) {
			Rectangle contentBounds = box.getContentAreaEdge(box.getAbsX(), box.getAbsY(), c);
			((Java2DRendererBuilder.Graphics2DPaintingReplacedElement) replaced).paint(this, c, contentBounds.x,
					contentBounds.y, contentBounds.width, contentBounds.height);
		}
    }
    
    @Override
    public void setColor(FSColor color) {
        if (color instanceof FSRGBColor) {
            FSRGBColor rgb = (FSRGBColor) color;
            _graphics.setColor(new Color(rgb.getRed(), rgb.getGreen(), rgb.getBlue(), Math.round(rgb.getAlpha() * 255f)));
        } else {
            throw new RuntimeException("internal error: unsupported color class " + color.getClass().getName());
        }
    }

    @Override
    protected void drawLine(int x1, int y1, int x2, int y2) {
        _graphics.drawLine(x1, y1, x2, y2);
    }

    @Override
    public void drawRect(int x, int y, int width, int height) {
        _graphics.drawRect(x, y, width, height);
    }

    @Override
    public void fillRect(int x, int y, int width, int height) {
        _graphics.fillRect(x, y, width, height);
    }

    @Override
    public void translate(double tx, double ty) {
        _graphics.translate(tx, ty);
    }

    public Graphics2D getGraphics() {
        return _graphics;
    }

    @Override
    public void drawOval(int x, int y, int width, int height) {
        _graphics.drawOval(x, y, width, height);
    }

    @Override
    public void fillOval(int x, int y, int width, int height) {
        _graphics.fillOval(x, y, width, height);
    }

    @Override
    public Object getRenderingHint(Key key) {
        return _graphics.getRenderingHint(key);
    }

    @Override
    public void setRenderingHint(Key key, Object value) {
        _graphics.setRenderingHint(key, value);
    }
    
    @Override
    public void setFont(FSFont font) {
        this._font = (Java2DFont) font;
        _graphics.setFont(this._font.getAWTFonts().get(0));
    }

    public Java2DFont getFont() {
    	return this._font;
    }
    
    @Override
    public void setStroke(Stroke s) {
        _graphics.setStroke(s);
    }

    @Override
    public Stroke getStroke() {
        return _graphics.getStroke();
    }

    @Override
    public void fill(Shape s) {
        _graphics.fill(s);
    }
    
    @Override
    public void draw(Shape s) {
        _graphics.draw(s);
    }
    
    @Override
    public void drawImage(FSImage image, int x, int y, boolean interpolate) {
        if (image instanceof FSSVGImage) {
            // An SVG used as a CSS image: hand it back to the SVG drawer so it is drawn
            // rather than treated as a bitmap.
            ((FSSVGImage) image).drawSVG(this, x, y);
            return;
        }

		Object oldInterpolation = _graphics.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
		if (interpolate)
			_graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
		else
			_graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
					RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
			
        _graphics.drawImage(((AWTFSImage)image).getImage(), x, y, null);
		if (oldInterpolation != null)
			_graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, oldInterpolation);
    }

    @Override
    public boolean isSupportsCMYKColors() {
        return false;
    }

	@Override
	public void drawWithGraphics(float x, float y, float width, float height, OutputDeviceGraphicsDrawer renderer) {
		// Same as Graphics#create(x, y, width, height), except that it keeps the fractional
		// part of the area: truncating to whole pixels shaves the last sliver off artwork
		// sized in units that do not land on a pixel, such as 5mm.
		Graphics2D graphics = (Graphics2D) _graphics.create();
		graphics.clip(new Rectangle2D.Float(x, y, width, height));
		graphics.translate(x, y);
		renderer.render(graphics);
		graphics.dispose();
	}

    @Override
    public void setPaint(Paint paint) {
        _graphics.setPaint(paint);
    }

    public void setBidiReorderer(BidiReorderer _reorderer) {
        // TODO Auto-generated method stub
    }

    public void setRenderingContext(RenderingContext result) {
    }

    public void setRoot(BlockBox _root) {
    }

    public void initializePage(Graphics2D pageGraphics) {
        _graphics = pageGraphics;

        if (_graphics.getClip() != null) {
            _clipStack.push(_graphics.getClip());
        }

        if (_graphics.getTransform() != null) {
            _transformStack.push(_graphics.getTransform());
        } else {
            _transformStack.push(new AffineTransform());
        }
    }

	public void finish(RenderingContext c, BlockBox _root) {
	}

    @Override
    public void pushTransformLayer(AffineTransform transform) {
        _graphics.transform(transform);
        _transformStack.push(_graphics.getTransform());
    }

    /**
     * Paints what follows, until {@link #popOpacity()}, into an image of the area the
     * current clip leaves, which is then drawn at this opacity as one whole.
     */
    @Override
    public void pushOpacity(float opacity) {
        Shape clip = _graphics.getClip();
        Rectangle deviceBounds = clip != null ?
                _graphics.getTransform().createTransformedShape(clip).getBounds() :
                _graphics.getDeviceConfiguration().getBounds();

        if (deviceBounds.isEmpty()) {
            _opacityGroups.push(new OpacityGroup(_graphics, _clipStack, _transformStack, null, deviceBounds, opacity, null));
            return;
        }

        long pixels = (long) deviceBounds.width * deviceBounds.height;
        if (_opacityGroupPixels + pixels > maxOpacityGroupPixels()) {
            Composite composite = _graphics.getComposite();
            _opacityGroups.push(new OpacityGroup(_graphics, _clipStack, _transformStack, null, deviceBounds, opacity, composite));
            _graphics.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, opacity * alphaOf(composite)));
            return;
        }
        _opacityGroupPixels += pixels;

        BufferedImage image = new BufferedImage(deviceBounds.width, deviceBounds.height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D group = image.createGraphics();
        group.setRenderingHints(_graphics.getRenderingHints());
        group.setFont(_graphics.getFont());
        group.setPaint(_graphics.getPaint());
        group.setStroke(_graphics.getStroke());

        // The image's origin is at the top left of the area on the device.
        AffineTransform transform = AffineTransform.getTranslateInstance(-deviceBounds.x, -deviceBounds.y);
        transform.concatenate(_graphics.getTransform());
        group.setTransform(transform);
        if (clip != null) {
            group.setClip(clip);
        }

        _opacityGroups.push(new OpacityGroup(_graphics, _clipStack, _transformStack, image, deviceBounds, opacity, null));

        _graphics = group;
        _clipStack = new ArrayDeque<>();
        _transformStack = new ArrayDeque<>();
        if (group.getClip() != null) {
            _clipStack.push(group.getClip());
        }
        _transformStack.push(group.getTransform());
    }

    private static float alphaOf(Composite composite) {
        if (composite instanceof AlphaComposite &&
            ((AlphaComposite) composite).getRule() == AlphaComposite.SRC_OVER) {
            return ((AlphaComposite) composite).getAlpha();
        }
        return 1f;
    }

    @Override
    public void popOpacity() {
        OpacityGroup open = _opacityGroups.pop();
        if (open.outerComposite != null) {
            _graphics.setComposite(open.outerComposite);
            return;
        }
        if (open.image == null) {
            return;
        }
        _opacityGroupPixels -= (long) open.image.getWidth() * open.image.getHeight();

        _graphics.dispose();
        _graphics = open.outer;
        _clipStack = open.outerClips;
        _transformStack = open.outerTransforms;

        AffineTransform transform = _graphics.getTransform();
        Composite composite = _graphics.getComposite();
        _graphics.setTransform(new AffineTransform());
        // Inside a group painted without an image, its opacity is in the composite.
        _graphics.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, open.opacity * alphaOf(composite)));
        _graphics.drawImage(open.image, open.deviceBounds.x, open.deviceBounds.y, null);
        _graphics.setComposite(composite);
        _graphics.setTransform(transform);
    }

    @Override
    public void popTransformLayer() {
        _transformStack.pop();
        AffineTransform transform = _transformStack.peek();
        _graphics.setTransform(transform);
    }

    @Override
    public void popClip() {
        _clipStack.pop();
        Shape previous = _clipStack.peek();
        _graphics.setClip(previous);
    }

    @Override
    public void pushClip(Shape s) {
        _graphics.clip(s);
        _clipStack.push(_graphics.getClip());
    }

    @Override
    public Object startStructure(StructureType type, Box box) {
        return null;
    }

    @Override
    public void endStructure(Object token) {
    }

    @Override
    public void drawBlurredShadow(BlurredShadow shadow, int x, int y, FSColor color) {
        Rectangle2D bounds = shadow.getBounds();
        Paint oldPaint = _graphics.getPaint();
        setColor(color);
        _graphics.setPaint(new BlurredShadowPaint(shadow, x, y, _graphics.getColor()));
        _graphics.fill(new Rectangle2D.Double(
                x + bounds.getX(), y + bounds.getY(), bounds.getWidth(), bounds.getHeight()));
        _graphics.setPaint(oldPaint);
    }

    @Override
    public void drawLinearGradient(FSLinearGradient lg, Shape bounds) {
        List<StopPoint> stopPoints = lg.getStopPoints();

        if (stopPoints.size() < 2 || lg.getGradientLineLength() == 0f) {
            return;
        }

        // The ramp of colours runs from the first stop point to the last, both of
        // which are positioned along the gradient line and may sit well short of its
        // ends. The rest of the box takes the colour of the nearest of the two.
        float axisStart = lg.getAxisStart();
        float axisLength = lg.getAxisEnd() - axisStart;

        List<Color> colors = new ArrayList<>(stopPoints.size());
        List<Float> fractions = new ArrayList<>(stopPoints.size());

        for (StopPoint sp : stopPoints) {
            float fraction = (sp.getLength() - axisStart) / axisLength;

            if (!fractions.isEmpty()) {
                // LinearGradientPaint insists on strictly increasing fractions, so two
                // stops at the same position are nudged as little apart as possible.
                fraction = Math.max(fraction, Math.nextUp(fractions.get(fractions.size() - 1)));

                if (fraction > 1f) {
                    // There is no room left for another change of colour, so this stop
                    // and any after it could not be seen anyway.
                    break;
                }
            }

            FSRGBColor col = (FSRGBColor) sp.getColor();

            colors.add(awtColor(col));
            fractions.add(fraction);
        }

        if (fractions.size() < 2) {
            return;
        }

        float[] fractionArray = new float[fractions.size()];
        for (int i = 0; i < fractions.size(); i++) {
            fractionArray[i] = fractions.get(i);
        }

        Rectangle rect = bounds.getBounds();
        Point2D pt1 = pointOnGradientLine(lg, rect, axisStart);
        Point2D pt2 = pointOnGradientLine(lg, rect, lg.getAxisEnd());

        Paint oldPaint = _graphics.getPaint();
        _graphics.setPaint(new LinearGradientPaint(
                pt1, pt2, fractionArray, colors.toArray(new Color[0])));
        _graphics.fill(bounds);
        _graphics.setPaint(oldPaint);
    }

    @Override
    public void drawRadialGradient(FSRadialGradient rg, Shape bounds) {
        List<StopPoint> stopPoints = rg.getStopPoints();
        float end = rg.getAxisEnd();
        if (stopPoints.size() < 2 || end <= 0) {
            return;
        }

        // RadialGradientPaint takes fractions of its radius from the center, from 0;
        // the stops of a repeating gradient may start before the center, so the color
        // at the center is interpolated.
        List<Float> fractions = new ArrayList<>();
        List<Color> colors = new ArrayList<>();
        for (int i = 0; i < stopPoints.size(); i++) {
            StopPoint sp = stopPoints.get(i);
            float pos = sp.getLength();
            if (pos < 0) {
                StopPoint next = i + 1 < stopPoints.size() ? stopPoints.get(i + 1) : null;
                if (next != null && next.getLength() > 0) {
                    float t = -pos / (next.getLength() - pos);
                    fractions.add(0f);
                    colors.add(mix((FSRGBColor) sp.getColor(), (FSRGBColor) next.getColor(), t));
                }
                continue;
            }
            float fraction = pos / end;
            if (!fractions.isEmpty()) {
                fraction = Math.max(fraction, Math.nextUp(fractions.get(fractions.size() - 1)));
                if (fraction > 1f) {
                    break;
                }
            }
            fractions.add(fraction);
            colors.add(awtColor((FSRGBColor) sp.getColor()));
        }

        if (fractions.size() < 2) {
            return;
        }

        float[] fractionArray = new float[fractions.size()];
        for (int i = 0; i < fractionArray.length; i++) {
            fractionArray[i] = fractions.get(i);
        }

        Rectangle rect = bounds.getBounds();
        double cx = rect.getMinX() + rg.getCenterX();
        double cy = rect.getMinY() + rg.getCenterY();
        AffineTransform ellipse = new AffineTransform();
        ellipse.translate(cx, cy);
        ellipse.scale(1, rg.getRadiusY() / rg.getRadiusX());
        ellipse.translate(-cx, -cy);

        Paint oldPaint = _graphics.getPaint();
        _graphics.setPaint(new RadialGradientPaint(
                new Point2D.Double(cx, cy), end, new Point2D.Double(cx, cy),
                fractionArray, colors.toArray(new Color[0]),
                MultipleGradientPaint.CycleMethod.NO_CYCLE,
                MultipleGradientPaint.ColorSpaceType.SRGB, ellipse));
        _graphics.fill(bounds);
        _graphics.setPaint(oldPaint);
    }

    private static Color awtColor(FSRGBColor col) {
        return new Color(col.getRed() / 255f, col.getGreen() / 255f, col.getBlue() / 255f, col.getAlpha());
    }

    private static Color mix(FSRGBColor a, FSRGBColor b, float t) {
        return new Color(
                (a.getRed() + (b.getRed() - a.getRed()) * t) / 255f,
                (a.getGreen() + (b.getGreen() - a.getGreen()) * t) / 255f,
                (a.getBlue() + (b.getBlue() - a.getBlue()) * t) / 255f,
                a.getAlpha() + (b.getAlpha() - a.getAlpha()) * t);
    }

    /**
     * The point the given distance along the gradient line, in the coordinate
     * space of the box being painted.
     */
    private static Point2D pointOnGradientLine(FSLinearGradient lg, Rectangle rect, float distance) {
        double fraction = distance / lg.getGradientLineLength();

        return new Point2D.Double(
                lg.getX1() + ((lg.getX2() - lg.getX1()) * fraction) + rect.getMinX(),
                lg.getY1() + ((lg.getY2() - lg.getY1()) * fraction) + rect.getMinY());
    }
}
