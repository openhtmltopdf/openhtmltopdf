package com.openhtmltopdf.java2d;

import java.awt.Color;
import java.awt.Paint;
import java.awt.PaintContext;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Transparency;
import java.awt.geom.AffineTransform;
import java.awt.geom.NoninvertibleTransformException;
import java.awt.geom.Rectangle2D;
import java.awt.image.ColorModel;
import java.awt.image.Raster;
import java.awt.image.WritableRaster;

import com.openhtmltopdf.render.BlurredShadow;

/**
 * Paints a color with the coverage of a blurred box shadow. Only the pixels asked for
 * are worked out, so a shadow much larger than the image takes no more memory.
 */
class BlurredShadowPaint implements Paint {
    private static final int MAX_STEPS_PER_SIDE = 200;

    private final BlurredShadow.Grid _grid;
    private final double _x;
    private final double _y;
    private final Color _color;

    BlurredShadowPaint(BlurredShadow shadow, double x, double y, Color color) {
        _grid = shadow.createGrid(MAX_STEPS_PER_SIDE);
        _x = x;
        _y = y;
        _color = color;
    }

    @Override
    public int getTransparency() {
        return Transparency.TRANSLUCENT;
    }

    @Override
    public PaintContext createContext(ColorModel cm, Rectangle deviceBounds, Rectangle2D userBounds,
            AffineTransform xform, RenderingHints hints) {
        AffineTransform toShadow;
        try {
            toShadow = xform.createInverse();
        } catch (NoninvertibleTransformException e) {
            // Nothing painted under this transform shows.
            toShadow = new AffineTransform();
        }
        toShadow.preConcatenate(AffineTransform.getTranslateInstance(-_x, -_y));
        return new Context(toShadow);
    }

    private class Context implements PaintContext {
        private final AffineTransform _toShadow;

        private Context(AffineTransform toShadow) {
            _toShadow = toShadow;
        }

        @Override
        public ColorModel getColorModel() {
            return ColorModel.getRGBdefault();
        }

        @Override
        public Raster getRaster(int x, int y, int w, int h) {
            WritableRaster raster = getColorModel().createCompatibleWritableRaster(w, h);
            int rgb = _color.getRGB() & 0xffffff;
            int[] row = new int[w];
            double[] point = new double[2];
            for (int j = 0; j < h; j++) {
                for (int i = 0; i < w; i++) {
                    point[0] = x + i + 0.5;
                    point[1] = y + j + 0.5;
                    _toShadow.transform(point, 0, point, 0, 1);
                    long alpha = Math.round(_color.getAlpha() * _grid.coverageAt(point[0], point[1]));
                    row[i] = (int) alpha << 24 | rgb;
                }
                raster.setDataElements(0, j, w, 1, row);
            }
            return raster;
        }

        @Override
        public void dispose() {
        }
    }
}
