/*
 * {{{ header & license
 * Copyright (c) 2006 Wisconsin Court System
 * Copyright (c) 2009 Patrick Wright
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
package com.openhtmltopdf.java2d.image;

import com.openhtmltopdf.extend.FSImage;
import com.openhtmltopdf.util.ExifOrientation;

import java.awt.*;
import java.awt.image.BufferedImage;

public abstract class AWTFSImage implements FSImage {
    private static final FSImage NULL_FS_IMAGE = new NullImage();

    public static FSImage createImage(Image img) {
        if (img == null) {
            return NULL_FS_IMAGE;
        } else {
            BufferedImage bimg;
            if (img instanceof BufferedImage) {
                bimg = ImageUtil.makeCompatible((BufferedImage) img);
            } else {
                bimg = ImageUtil.convertToBufferedImage(img, BufferedImage.TYPE_INT_ARGB);
            }
            return new NewAWTFSImage(bimg);
        }
    }

    /**
     * @param orientation the EXIF orientation of the image, see {@link ExifOrientation}.
     * The image is turned as it says (CSS image-orientation: from-image).
     */
    public static FSImage createImage(Image img, int orientation) {
        FSImage stored = createImage(img);
        if (orientation == ExifOrientation.NORMAL || !(stored instanceof NewAWTFSImage)) {
            return stored;
        }
        BufferedImage raw = ((NewAWTFSImage) stored).getImage();
        boolean swap = ExifOrientation.swapsAxes(orientation);
        int width = swap ? raw.getHeight() : raw.getWidth();
        int height = swap ? raw.getWidth() : raw.getHeight();

        BufferedImage shown = new BufferedImage(width, height, raw.getType() == 0 ? BufferedImage.TYPE_INT_ARGB : raw.getType());
        Graphics2D g = shown.createGraphics();
        try {
            g.drawImage(raw, ExifOrientation.transform(orientation, width, height), null);
        } finally {
            g.dispose();
        }
        return new NewAWTFSImage(shown, raw);
    }

    protected AWTFSImage() {
    }

    public abstract BufferedImage getImage();


    static class NewAWTFSImage extends AWTFSImage {
        private BufferedImage img;
        /** Set when scaled past the pixel limit: the size taken, while nothing is drawn. */
        private int blankWidth = -1;
        private int blankHeight;
        /** The image as stored, if it is shown turned by its EXIF orientation. */
        private final BufferedImage stored;

        public NewAWTFSImage(BufferedImage img) {
            this(img, null);
        }

        NewAWTFSImage(BufferedImage img, BufferedImage stored) {
            this.img = img;
            this.stored = stored;
        }

        @Override
        public FSImage withoutImageOrientation() {
            return stored != null ? new NewAWTFSImage(stored) : this;
        }

        @Override
        public int getWidth() {
            return blankWidth >= 0 ? blankWidth : img.getWidth(null);
        }

        @Override
        public int getHeight() {
            return blankWidth >= 0 ? blankHeight : img.getHeight(null);
        }

        @Override
        public BufferedImage getImage() {
            return blankWidth >= 0 ? NullImage.EMPTY_IMAGE : img;
        }

        @Override
        public void scale(int width, int height) {
            if (width > 0 || height > 0) {
                int currentWith = getWidth();
                int currentHeight = getHeight();
                int targetWidth = width;
                int targetHeight = height;

                if (targetWidth == -1) {
                    targetWidth = (int)(currentWith * ((double)targetHeight / currentHeight));
                }

                if (targetHeight == -1) {
                    targetHeight = (int)(currentHeight * ((double)targetWidth / currentWith));
                }

                if (currentWith != targetWidth || currentHeight != targetHeight) {
                    if (ImageUtil.scaledExceedsPixelLimit(currentWith, currentHeight, targetWidth, targetHeight)) {
                        // A side of 0 or less keeps the side of the image when scaled, so check that size.
                        blankWidth = targetWidth <= 0 ? currentWith : targetWidth;
                        blankHeight = targetHeight <= 0 ? currentHeight : targetHeight;
                    } else {
                        blankWidth = -1;
                        img = ImageUtil.getScaledInstance(img, targetWidth, targetHeight);
                    }
                }
            }
        }
    }

    private static class NullImage extends AWTFSImage {
        private static final BufferedImage EMPTY_IMAGE = ImageUtil.createTransparentImage(1, 1);

        @Override
        public int getWidth() {
            return 0;
        }

        @Override
        public int getHeight() {
            return 0;
        }

        @Override
        public void scale(int width, int height) {
        }

        @Override
        public BufferedImage getImage() {
            return EMPTY_IMAGE;
        }
    }
}
