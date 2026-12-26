package com.openhtmltopdf.pdfboxout;

import java.awt.geom.Rectangle2D;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.util.zip.DeflaterOutputStream;

import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSFloat;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.color.PDDeviceRGB;
import org.apache.pdfbox.pdmodel.graphics.shading.PDShading;
import org.apache.pdfbox.pdmodel.graphics.shading.PDShadingType5;
import org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAppearanceStream;

import com.openhtmltopdf.render.BlurredShadow;

/**
 * Creates the soft masks blurred box shadows are painted through.
 *
 * <p>A mask covers the unit square, which has to be mapped onto
 * {@link BlurredShadow#getBounds()}. In larger units, or left of or below the origin,
 * parts of the shadow are missing in macOS Preview and Safari: Core Graphics cuts off a
 * mesh in a soft mask as if its coordinates were pixels of the output.</p>
 */
class ShadowMaskHelper {
    /** Limits the size of a mask to some 160 x 160 grid points. */
    private static final int MAX_STEPS_PER_SIDE = 80;

    private static final int MAX_COORDINATE = 0xffff;
    private static final int BYTES_PER_VERTEX = 7;
    private static final int PNG_UP = 2;

    private ShadowMaskHelper() {
    }

    /**
     * A graphics state whose soft mask is the coverage of the shadow, on the unit square.
     */
    static PDExtendedGraphicsState createMask(PDDocument doc, BlurredShadow shadow) throws IOException {
        PDAppearanceStream form = new PDAppearanceStream(doc);
        form.setBBox(new PDRectangle(1, 1));
        form.setResources(new PDResources());

        try (PDPageContentStream content = new PDPageContentStream(doc, form)) {
            content.shadingFill(createShading(doc, shadow.createGrid(MAX_STEPS_PER_SIDE), shadow.getBounds()));
        }
        return createLuminosityMask(form);
    }

    /**
     * A graphics state whose soft mask is the luminosity of the form, in DeviceRGB, which
     * is black where nothing is painted.
     */
    static PDExtendedGraphicsState createLuminosityMask(PDAppearanceStream form) {
        COSDictionary group = new COSDictionary();
        group.setItem(COSName.TYPE, COSName.GROUP);
        group.setItem(COSName.S, COSName.TRANSPARENCY);
        group.setItem(COSName.CS, COSName.DEVICERGB);
        group.setBoolean(COSName.I, true);
        form.getCOSObject().setItem(COSName.GROUP, group);

        COSDictionary mask = new COSDictionary();
        mask.setItem(COSName.TYPE, COSName.MASK);
        mask.setItem(COSName.S, COSName.LUMINOSITY);
        mask.setItem(COSName.G, form.getCOSObject());

        PDExtendedGraphicsState state = new PDExtendedGraphicsState();
        state.getCOSObject().setItem(COSName.SMASK, mask);
        return state;
    }

    /**
     * The coverage as a lattice-form mesh, which viewers interpolate between the points
     * of the grid: 16 bits for each coordinate and 8 for each color component. The coverage
     * is a gray in RGB, as the renderer of PDFBox shows steps in a mask in DeviceGray.
     */
    private static PDShading createShading(PDDocument doc, BlurredShadow.Grid grid, Rectangle2D bounds) throws IOException {
        COSStream stream = doc.getDocument().createCOSStream();
        PDShadingType5 shading = new PDShadingType5(stream);
        shading.setShadingType(PDShading.SHADING_TYPE5);
        shading.setColorSpace(PDDeviceRGB.INSTANCE);
        shading.setBitsPerCoordinate(16);
        shading.setBitsPerComponent(8);
        shading.setVerticesPerRow(grid.getColumnCount());

        // The ranges of x, y, red, green and blue.
        COSArray decode = new COSArray();
        for (int i = 0; i < 5; i++) {
            decode.add(new COSFloat(0));
            decode.add(new COSFloat(1));
        }
        shading.setDecodeValues(decode);

        writeVertices(stream, grid, bounds);
        return shading;
    }

    /**
     * Writes the points row by row, each row as its difference to the one above (the PNG
     * "up" predictor). Hardly anything but the changes of the coverage is left then,
     * which makes the compressed stream several times smaller.
     */
    private static void writeVertices(COSStream stream, BlurredShadow.Grid grid, Rectangle2D bounds) throws IOException {
        int rowLength = grid.getColumnCount() * BYTES_PER_VERTEX;

        COSDictionary parameters = new COSDictionary();
        parameters.setInt(COSName.PREDICTOR, 12);
        parameters.setInt(COSName.COLUMNS, rowLength);
        stream.setItem(COSName.FILTER, COSName.FLATE_DECODE);
        stream.setItem(COSName.DECODE_PARMS, parameters);

        try (OutputStream out = new DeflaterOutputStream(stream.createRawOutputStream())) {
            byte[] above = new byte[rowLength];
            for (int row = 0; row < grid.getRowCount(); row++) {
                ByteBuffer vertices = ByteBuffer.allocate(rowLength);
                int y = encode(grid.getY(row), bounds.getMinY(), bounds.getHeight());
                for (int column = 0; column < grid.getColumnCount(); column++) {
                    vertices.putShort((short) encode(grid.getX(column), bounds.getMinX(), bounds.getWidth()));
                    vertices.putShort((short) y);
                    byte gray = (byte) Math.round(grid.getCoverage(column, row) * 255);
                    vertices.put(gray).put(gray).put(gray);
                }

                byte[] current = vertices.array();
                out.write(PNG_UP);
                for (int i = 0; i < rowLength; i++) {
                    out.write(current[i] - above[i]);
                }
                above = current;
            }
        }
    }

    private static int encode(double value, double min, double size) {
        long encoded = Math.round((value - min) / size * MAX_COORDINATE);
        return (int) Math.max(0, Math.min(MAX_COORDINATE, encoded));
    }
}
