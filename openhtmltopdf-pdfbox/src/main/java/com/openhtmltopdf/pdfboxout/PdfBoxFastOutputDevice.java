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
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this program; if not, write to the Free Software
 * Foundation, Inc., 59 Temple Place - Suite 330, Boston, MA 02111-1307, USA.
 * }}}
 */
package com.openhtmltopdf.pdfboxout;

import com.openhtmltopdf.bidi.BidiReorderer;
import com.openhtmltopdf.bidi.BidiSplitter;
import com.openhtmltopdf.bidi.SimpleBidiReorderer;
import com.openhtmltopdf.css.constants.IdentValue;
import com.openhtmltopdf.css.parser.FSCMYKColor;
import com.openhtmltopdf.css.parser.FSColor;
import com.openhtmltopdf.css.parser.FSRGBColor;
import com.openhtmltopdf.css.style.CalculatedStyle;
import com.openhtmltopdf.css.style.CssContext;
import com.openhtmltopdf.css.style.derived.FSLinearGradient;
import com.openhtmltopdf.css.style.derived.FSLinearGradient.StopPoint;
import com.openhtmltopdf.css.style.derived.FSRadialGradient;
import com.openhtmltopdf.css.value.FontSpecification;
import com.openhtmltopdf.extend.FSImage;
import com.openhtmltopdf.extend.OutputDevice;
import com.openhtmltopdf.extend.OutputDeviceGraphicsDrawer;
import com.openhtmltopdf.extend.StructureType;
import com.openhtmltopdf.extend.TextRenderer;
import com.openhtmltopdf.layout.SharedContext;
import com.openhtmltopdf.outputdevice.helper.FontResolverHelper;
import com.openhtmltopdf.pdfboxout.PdfBoxFontResolver.FontDescription;
import com.openhtmltopdf.pdfboxout.PdfBoxUtil.Metadata;
import com.openhtmltopdf.pdfboxout.fontstore.FontNotFoundException;
import com.openhtmltopdf.render.*;
import com.openhtmltopdf.render.displaylist.DisplayListContainer;
import com.openhtmltopdf.simple.extend.ReplacedElementScaleHelper;
import com.openhtmltopdf.util.ArrayUtil;
import com.openhtmltopdf.util.ExifOrientation;
import com.openhtmltopdf.util.LogMessageId;
import com.openhtmltopdf.util.OpenUtil;
import com.openhtmltopdf.util.XRLog;
import de.rototor.pdfbox.graphics2d.PdfBoxGraphics2D;
import de.rototor.pdfbox.graphics2d.PdfBoxGraphics2DFontTextDrawer;

import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAppearanceStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.pdmodel.graphics.shading.PDShading;
import org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState;
import org.apache.pdfbox.pdmodel.graphics.state.RenderingMode;
import org.apache.pdfbox.util.Matrix;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.awt.*;
import java.awt.RenderingHints.Key;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.*;
import java.util.List;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import javax.imageio.ImageIO;

public class PdfBoxFastOutputDevice extends AbstractOutputDevice implements OutputDevice, PdfBoxOutputDevice {
    //
    // A discussion on units:
    //   PDF points are defined as 1/72 inch.
    //   CSS pixels are defined as 1/96 inch.
    //   PDF text units are defined as 1/1000 of a PDF point.
    //   OpenHTMLtoPDF dots are defined as 1/20 of a CSS pixel.
    //   Therefore dots per point is 20 * 96/72 or about 26.66.
    //   Dividing by _dotsPerPoint will convert OpenHTMLtoPDF dots to PDF points.
    //   Theoretically, this is all configurable, but not tested at all with other values.
    //
    
    private enum GraphicsOperation {
        FILL,
        STROKE,
        CLIP;
    }

    private static class PageState {
        // The actual fill and stroke colors set on the PDF graphics stream.
        // We keep these so we don't bloat the PDF with unneeded color calls.
        private FSColor fillColor;
        private FSColor strokeColor;

        // The alpha constants (/ca and /CA) currently applied on the PDF
        // graphics stream. The PDF default is fully opaque.
        private float fillAlpha = 1f;
        private float strokeAlpha = 1f;

        // The bounds of the clip in device space (top down), null for the whole page.
        private Rectangle2D clip;

        // The transformation the PDF graphics stream applies, in PDF points, from
        // the transforms pushed on it: what maps the content's coordinates to the page.
        private AffineTransform ctm = new AffineTransform();

        private PageState copy() {
            PageState ret = new PageState();

            ret.fillColor = this.fillColor;
            ret.strokeColor = this.strokeColor;
            ret.fillAlpha = this.fillAlpha;
            ret.strokeAlpha = this.strokeAlpha;
            ret.clip = this.clip;
            ret.ctm = this.ctm;

            return ret;
        }
    }
    
    private static final AffineTransform IDENTITY = new AffineTransform();

    /** Largest real value PDF/A-1 allows in a content stream. */
    static final float PDFA1_MAX_REAL = 32767f;
    private static final float SAFE_REAL_SLACK = 100f;
    private static final float PAGE_CLIP_MARGIN = 100f;
    private static final BasicStroke STROKE_ONE = new BasicStroke(1);
    private static final boolean ROUND_RECT_DIMENSIONS_DOWN = false;

    // The current PDF page.
    private PDPage _page;
    
    // A wrapper around the IOException throwing content stream methods which only throws runtime exceptions.
    // Created for every page.
    private PdfContentStreamAdapter _cp;
    
    // We need the page height because the project uses top down units which PDFs use bottom up units.
    // This is in PDF points unit (1/72 inch).
    private float _pageHeight;

    // The desired font as set by setFont.
    // This may not yet be set on the PDF text stream.
    private PdfBoxFSFont _font;

    // This transform is a scale and translate.
    // It scales from internal dots to PDF points.
    // It translates positions to implement page margins.
    private AffineTransform _transform = new AffineTransform();

    // The desired colors as set by setColor.
    // To make sure this color is set on the PDF graphics stream call ensureFillColor or ensureStrokeColor.
    private final PageState _desiredPageState = new PageState();
    
    // The page state stack
    private final Deque<PageState> _pageStateStack = new ArrayDeque<>();

    // The currently set stroke. This will not yet be set on the PDF graphics stream.
    // This is already transformed to PDF points units.
    // Call setStrokeDiff to set this on the PDF graphics stream.
    private Stroke _stroke = null;
    
    // Same as _stroke, but not transformed. That is, it is in internal dots units.
    private Stroke _originalStroke = null;
    
    // The currently set stroke on the PDF graphics stream. When we call setStokeDiff
    // this is compared with _stroke and only the differences are output to the graphics stream.
    private Stroke _oldStroke = null;

    // Essentially per-run global variables.
    private SharedContext _sharedContext;
    
    // The project internal dots per PDF point unit. See discussion of units above.
    private float _dotsPerPoint;

    // The PDF document. Note: We are not responsible for closing it.
    private PDDocument _writer;

    // Manages bookmarks for the current document.
    private PdfBoxBookmarkManager _bmManager;

    // Contains a list of metadata items for the document.
    private final List<Metadata> _metadata = new ArrayList<>();

    // Contains all the state needed to manage form controls
    private final PdfBoxPerDocumentFormState _formState = new PdfBoxPerDocumentFormState();
    
    // The root box in the document. We keep this so we can search for specific boxes below it
    // such as links or form controls which we need to position.
    private Box _root;

    // In theory, we can append to a PDF document, rather than creating new. This keeps the start page
    // so we can use it to offset when we need to know the PDF page number.
    // NOTE: Not tested recently, this feature may be broken.
    private int _startPageNo;
    
    // Whether we are in test mode, currently not used here, but keep around in case we need it down the track.
    @SuppressWarnings("unused")
    private final boolean _testMode;
    
    // Link manage handles a links. We add the link in paintBackground and then output links when the document is finished.
    private PdfBoxFastLinkManager _linkManager;

    // Named destination manager, to track where we have named destinations to create which are then written when the document is finished.
    private PdfBoxNamedDestinationManager _namedDestinationManager;

    // Not used currently.
    private RenderingContext _renderingContext;

    // The bidi reorderer is responsible for shaping Arabic text, deshaping and 
    // converting RTL text into its visual order.
    private BidiReorderer _reorderer = new SimpleBidiReorderer();

    // Font Mapping for the Graphics2D output
    private PdfBoxGraphics2DFontTextDrawer _fontTextDrawer;
    
    // If we are attempting to be PDF/UA compliant (ie tagged pdf), a helper, otherwise null.
    private PdfBoxAccessibilityHelper _pdfUa;
    private final boolean _pdfUaConform;
    
    private final boolean _pdfAConform;

    private final PdfRendererBuilder.PdfAConformance _pdfAConformance;

    // Cached ExtGState resources per alpha value, so the same alpha reuses
    // one graphics state object per document. Must not outlive this device
    // (one document) as COS objects can not be shared between documents.
    private final Map<Float, PDExtendedGraphicsState> _fillAlphaStates = new HashMap<>();

    /**
     * An open opacity group: the form its content goes into, and the stream it is
     * drawn into when it is closed. Null for a group that is painted opaque.
     */
    private static class OpacityGroup {
        private final PdfContentStreamAdapter outer;
        private final PDAppearanceStream form;
        private final float opacity;

        private OpacityGroup(PdfContentStreamAdapter outer, PDAppearanceStream form, float opacity) {
            this.outer = outer;
            this.form = form;
            this.opacity = opacity;
        }
    }

    private final Deque<Optional<OpacityGroup>> _opacityGroups = new ArrayDeque<>();
    private final Map<Float, PDExtendedGraphicsState> _groupAlphaStates = new HashMap<>();
    private final Map<Float, PDExtendedGraphicsState> _strokeAlphaStates = new HashMap<>();

    // Soft masks of blurred box shadows, shared by boxes of the same shape.
    private final Map<BlurredShadow, PDExtendedGraphicsState> _shadowMasks = new HashMap<>();

    /**
     * Form objects that may be stamped more than once, by identity of what produced them.
     * Used for content that is drawn repeatedly, such as a repeating SVG background image.
     */
    private final Map<Object, PDFormXObject> _reusableForms = new IdentityHashMap<>();

    // Whether we already warned that transparency is not allowed in PDF/A-1.
    private boolean _transparencyNotAllowedWarned;
    private boolean _opacityNotAllowedWarned;
    private boolean _blurNotAllowedWarned;
    private boolean _gradientAlphaNotAllowedWarned;

    public PdfBoxFastOutputDevice(float dotsPerPoint, boolean testMode, boolean pdfUaConform, boolean pdfAConform) {
        // Without knowing the PDF/A part, conservatively assume PDF/A-1 which
        // does not allow transparency.
        this(dotsPerPoint, testMode, pdfUaConform,
                pdfAConform ? PdfRendererBuilder.PdfAConformance.PDFA_1_B : PdfRendererBuilder.PdfAConformance.NONE);
    }

    public PdfBoxFastOutputDevice(float dotsPerPoint, boolean testMode, boolean pdfUaConform, PdfRendererBuilder.PdfAConformance pdfAConformance) {
        _dotsPerPoint = dotsPerPoint;
        _testMode = testMode;
        _pdfUaConform = pdfUaConform;
        _pdfAConformance = pdfAConformance;
        _pdfAConform = pdfAConformance != PdfRendererBuilder.PdfAConformance.NONE;
    }

    /**
     * A left-to-right run in a kerned font is drawn with the runs
     * {@link PdfBoxTextRenderer} measured it with; all other text as before.
     * The hyphen a soft hyphen displays was measured without kerning, also where
     * <code>word-wrap: break-word</code> broke the line after the soft hyphen, so
     * it is drawn behind a soft hyphen, which stops kerning.
     */
    @Override
    protected void drawInlineTextString(RenderingContext c, InlineText inlineText, String text,
            float x, float y, JustificationInfo info) {
        if (_font.isKerning() && inlineText.getTextDirection() == BidiSplitter.LTR) {
            String runs = inlineText.isEndsOnSoftHyphen() ?
                    text.substring(0, text.length() - 1) + "\u00ad-" : text;
            drawKernedString(runs, x, y, info);
        } else {
            super.drawInlineTextString(c, inlineText, text, x, y, info);
        }
    }

    @Override
    public void setWriter(PDDocument writer) {
        _writer = writer;
    }

    @Override
    public PDDocument getWriter() {
        return _writer;
    }

    /**
     * Start a page. A new PDF page starts a new content stream so all graphics state has to be 
     * set back to default.
     */
    @Override
    public void initializePage(PDPageContentStream currentPage, PDPage page, float height) {
        _cp = new PdfContentStreamAdapter(currentPage);
        _page = page;
        _pageHeight = height;
        
        _desiredPageState.fillColor = null;
        _desiredPageState.strokeColor = null;
        
        pushState(new PageState());
        
        _transform = new AffineTransform();
        _transform.scale(1.0d / _dotsPerPoint, 1.0d / _dotsPerPoint);

        _stroke = transformStroke(STROKE_ONE);
        _originalStroke = _stroke;
        _oldStroke = _stroke;

        setStrokeDiff(_stroke, null);
        
        if (_pdfUa != null) {
            _pdfUa.startPage(_page, _cp, _renderingContext, _pageHeight, _transform);
        }
    }
    
    private PageState currentState() {
        return _pageStateStack.peekFirst();
    }
    
    private void pushState(PageState state) {
        _pageStateStack.addFirst(state);
    }
    
    private PageState popState() {
        return _pageStateStack.removeFirst();
    }

    @Override
    public void finishPage() {
        _cp.closeContent();
        popState();
        
        if (_pdfUa != null) {
            _pdfUa.endPage();
        }
    }

    @Override
    public void paintReplacedElement(RenderingContext c, BlockBox box) {
        PdfBoxReplacedElement element = (PdfBoxReplacedElement) box.getReplacedElement();
        element.paint(c, this, box);
    }

    /**
     * We use paintBackground to do extra stuff such as processing links, forms and form controls.
     */
    @Override
    public void paintBackground(RenderingContext c, Box box) {
        super.paintBackground(c, box);

        // processLinkLater will take care of making sure it is actually a link.
        _linkManager.processLinkLater(c, box, _page, _pageHeight, _transform);
       
        if (box.getElement() != null && box.getElement().getNodeName().equals("form")) {
            _formState.addFormIfRequired(box, this);
        } else if (box.getElement() != null &&
                   ArrayUtil.isOneOf(box.getElement().getNodeName(), "input", "textarea", "button", "select", "openhtmltopdf-combo")) {
            // Add controls to list to process later. We do this in case we paint a control background
            // before its associated form.
            _formState.addControlIfRequired(box, _page, _transform, c, _pageHeight);
        }
    }

	private void processControls(RenderingContext renderingContext) {
		_formState.processControls(_sharedContext, _writer, _root, renderingContext, _pdfAConform);
    }

    /**
     * Given a value in dots units, converts to PDF points.
     */
    @Override
    public float getDeviceLength(float length) {
        return length / _dotsPerPoint;
    }

    @Override
    public void drawBorderLine(Shape bounds, int side, int lineWidth, boolean solid) {
        draw(bounds);
    }

    @Override
    public void setColor(FSColor color) {
        if (color instanceof FSRGBColor) {
             this._desiredPageState.fillColor = color;
             this._desiredPageState.strokeColor = color;
        } else if (color instanceof FSCMYKColor) {
            this._desiredPageState.fillColor = color;
            this._desiredPageState.strokeColor = color;
        } else {
            assert(color instanceof FSRGBColor || color instanceof FSCMYKColor);
        }
    }

    @Override
    public void draw(Shape s) {
        followPath(s, GraphicsOperation.STROKE);
    }

    @Override
    protected void drawLine(int x1, int y1, int x2, int y2) {
        Line2D line = new Line2D.Double(x1, y1, x2, y2);
        draw(line);
    }

    @Override
    public void drawRect(int x, int y, int width, int height) {
        draw(new Rectangle(x, y, width, height));
    }

    @Override
    public void drawOval(int x, int y, int width, int height) {
        Ellipse2D oval = new Ellipse2D.Float(x, y, width, height);
        draw(oval);
    }

    @Override
    public void fill(Shape s) {
        followPath(s, GraphicsOperation.FILL);
    }

    @Override
    public void fillRect(int x, int y, int width, int height) {
        if (ROUND_RECT_DIMENSIONS_DOWN) {
            fill(new Rectangle(x, y, width - 1, height - 1));
        } else {
            fill(new Rectangle(x, y, width, height));
        }
    }

    @Override
    public void fillOval(int x, int y, int width, int height) {
        Ellipse2D oval = new Ellipse2D.Float(x, y, width, height);
        fill(oval);
    }

    @Override
    public void translate(double tx, double ty) {
        _transform.translate(tx, ty);
    }

    @Override
    public Object getRenderingHint(Key key) {
        return null;
    }

    @Override
    public void setRenderingHint(Key key, Object value) {
    }

    @Override
    public void setFont(FSFont font) {
        _font = ((PdfBoxFSFont) font);
        if (_font.getFontDescriptions().isEmpty()) {
            throw new FontNotFoundException(this.getFontSpecification());
        }
    }

    /**
     * This returns a matrix that will convert y values to bottom up coordinate space (as used by PDFs).
     */
    private AffineTransform normalizeMatrix(AffineTransform current) {
        double[] mx = new double[6];
        AffineTransform result = new AffineTransform();
        result.getMatrix(mx);
        mx[3] = -1;
        mx[5] = _pageHeight;
        result = new AffineTransform(mx);
        result.concatenate(current);
        return result;
    }

    @Override
    public void drawString(String s, float x, float y, JustificationInfo info) {
        PDFont firstFont = _font.getFontDescriptions().get(0).getFont();

        String effectiveString = TextRenderer.getEffectivePrintableString(s);

        // First check if the string contains printable characters only and
        // will print with the current font entirely.
        try {
            firstFont.getStringWidth(effectiveString);
            // We got here, so all is good.
            drawStringFast(effectiveString, x, y, info, _font.getFontDescriptions().get(0), _font.getSize2D());
            return;
        }
        catch (Exception e) {
            // Fallthrough, we'll have to process the string into font runs.
        }
        
        List<FontRun> fontRuns = PdfBoxTextRenderer.divideIntoFontRuns(_font, effectiveString, _reorderer);
        
        float xOffset = 0f;
        for (FontRun run : fontRuns) {
            drawStringFast(run.string, x + xOffset, y, info, run.description, _font.getSize2D());
            try {
                if (info == null) {
                    xOffset += ((run.description.getFont().getStringWidth(run.string) / 1000f) * _font.getSize2D());
                } else {
                    xOffset += ((run.description.getFont().getStringWidth(run.string) / 1000f) * _font.getSize2D()) +
                               (run.spaceCharacterCount * info.getSpaceAdjust()) +
                               (run.otherCharacterCount * info.getNonSpaceAdjust());
                }
            } catch (Exception e) {
                XRLog.log(Level.WARNING, LogMessageId.LogMessageId0Param.RENDER_BUG_FONT_DIDNT_CONTAIN_EXPECTED_CHARACTER, e);
            }
        }
    }

    /**
     * A left-to-right run, drawn in the runs {@link PdfBoxTextRenderer#kernedRuns}
     * measured it with.
     */
    private void drawKernedString(String s, float x, float y, JustificationInfo info) {
        float xOffset = 0f;
        for (FontRun run : PdfBoxTextRenderer.kernedRuns(_font, s, _reorderer)) {
            drawStringFast(run.string, x + xOffset, y, info, run.description, _font.getSize2D(), run.kerning);
            xOffset += (run.width() / 1000f) * _font.getSize2D();
            if (info != null) {
                xOffset += (run.spaceCharacterCount * info.getSpaceAdjust()) +
                           (run.otherCharacterCount * info.getNonSpaceAdjust());
            }
        }
    }

    @Override
    public void drawStringFast(String s, float x, float y, JustificationInfo info, FontDescription desc, float fontSize) {
        drawStringFast(s, x, y, info, desc, fontSize, null);
    }

    /**
     * As {@link #drawStringFast(String, float, float, JustificationInfo, FontDescription, float)},
     * with the kerning after each character of <code>s</code>, or null.
     */
    private void drawStringFast(String s, float x, float y, JustificationInfo info, FontDescription desc, float fontSize,
            float[] kerning) {
        if (s.length() == 0)
            return;

        ensureFillColor();
        AffineTransform at = new AffineTransform(getTransform());
        at.translate(x, y);
        AffineTransform inverse = normalizeMatrix(at);
        AffineTransform flipper = AffineTransform.getScaleInstance(1, -1);
        inverse.concatenate(flipper);
        inverse.scale(_dotsPerPoint, _dotsPerPoint);
        double[] mx = new double[6];
        inverse.getMatrix(mx);
        
        float b = (float) mx[1];
        float c = (float) mx[2];
        
        fontSize = fontSize / _dotsPerPoint;
        
        boolean resetMode = false;
        FontSpecification fontSpec = getFontSpecification();
        if (fontSpec != null) {
            int need = FontResolverHelper.convertWeightToInt(fontSpec.fontWeight);
            int have = desc.getWeight();
            if (need > have) {
                _cp.setRenderingMode(RenderingMode.FILL_STROKE);
                // 4% of the font size for a face three weight steps too light,
                // pro rata below that: 1.33% for one step, 2.67% for two.
                int delta = Math.min(need - have, 300);
                float lineWidth = fontSize * (delta / 300f) * 0.04f;
                _cp.setLineWidth(lineWidth);
                resetMode = true;
                ensureStrokeColor();
            }
            if ((fontSpec.fontStyle == IdentValue.ITALIC) && (desc.getStyle() != IdentValue.ITALIC)) {
                b = 0f;
                c = 0.21256f;
            }
        }

        _cp.beginText();
        
        _cp.setFont(desc.getFont(), fontSize);
        _cp.setTextMatrix((float) mx[0], b, c, (float) mx[3], (float) mx[4], (float) mx[5]);

        if (info != null ) {
            // Note: Justification info is also used
            // to implement letter-spacing CSS property.
            // Justification must be done through TJ rendering
            // because Tw param does not work for UNICODE fonts
            Object[] array = makeJustificationArray(s, info, kerning);
            _cp.drawStringWithPositioning(array, desc.getLigatures());
        } else if (kerning != null) {
            _cp.drawStringWithPositioning(makeKerningArray(s, kerning), desc.getLigatures());
        } else {
            _cp.drawString(s, desc.getLigatures());
        }
        
        _cp.endText();

        if (resetMode) {
            _cp.setRenderingMode(RenderingMode.FILL);
            _cp.setLineWidth(1);
        }
    }

    /**
     * A TJ array placing every character with its justification offset and, when
     * <code>kerning</code> is not null, its pair kerning.
     */
    private Object[] makeJustificationArray(String s, JustificationInfo info, float[] kerning) {
        List<Object> data = new ArrayList<>(s.length() * 2);
        int[] codePoints = s.codePoints().toArray();

        for (int i = 0; i < codePoints.length; i++) {
            int cp = codePoints[i];
            data.add(String.valueOf(Character.toChars(cp)));

            float offset = InlineText.isJustifySpaceCodePoint(cp) ?
                    info.getSpaceAdjust() :
                    info.getNonSpaceAdjust();

            float adjustment = (-offset / _dotsPerPoint) * 1000 / (_font.getSize2D() / _dotsPerPoint);
            if (kerning != null) {
                // A TJ number moves the next glyph left, a kern value moves it right.
                adjustment -= kerning[i];
            }

            data.add(Float.valueOf(adjustment));
        }

        if (data.size() > 0) {
            int lastIndex = data.size() - 1;
            if (data.get(lastIndex) instanceof Float) {
                // The array should not end with a spacing value.
                data.remove(lastIndex);
            }
        }

        return data.toArray();
    }

    /**
     * A TJ array that splits the string only where a pair is kerned.
     */
    private static Object[] makeKerningArray(String s, float[] kerning) {
        List<Object> data = new ArrayList<>();
        StringBuilder run = new StringBuilder();
        int[] codePoints = s.codePoints().toArray();

        for (int i = 0; i < codePoints.length; i++) {
            run.appendCodePoint(codePoints[i]);

            if (kerning[i] != 0f && i + 1 < codePoints.length) {
                data.add(run.toString());
                // A TJ number moves the next glyph left, a kern value moves it right.
                data.add(Float.valueOf(-kerning[i]));
                run.setLength(0);
            }
        }

        if (run.length() > 0) {
            data.add(run.toString());
        }

        return data.toArray();
    }

    private AffineTransform getTransform() {
        return _transform;
    }

    private void ensureFillColor() {
        PageState state = currentState();
        if (state.fillColor == null || !(state.fillColor.equals(_desiredPageState.fillColor))) {
            state.fillColor = _desiredPageState.fillColor;

            if (state.fillColor instanceof FSRGBColor) {
                FSRGBColor rgb = (FSRGBColor) state.fillColor;
                _cp.setFillColor(rgb.getRed(), rgb.getGreen(), rgb.getBlue());
                ensureFillAlpha(effectiveAlpha(rgb));
            } else if (state.fillColor instanceof FSCMYKColor) {
                FSCMYKColor cmyk = (FSCMYKColor) state.fillColor;
                _cp.setFillColor(cmyk.getCyan(), cmyk.getMagenta(), cmyk.getYellow(), cmyk.getBlack());
                ensureFillAlpha(1f);
            }
            else {
                assert(state.fillColor instanceof FSRGBColor || state.fillColor instanceof FSCMYKColor);
            }
       }
    }

    private void ensureStrokeColor() {
        PageState state = currentState();
        if (state.strokeColor == null || !(state.strokeColor.equals(_desiredPageState.strokeColor))) {
            state.strokeColor = _desiredPageState.strokeColor;

            if (state.strokeColor instanceof FSRGBColor) {
                FSRGBColor rgb = (FSRGBColor) state.strokeColor;
                _cp.setStrokingColor(rgb.getRed(), rgb.getGreen(), rgb.getBlue());
                ensureStrokeAlpha(effectiveAlpha(rgb));
            } else if (state.strokeColor instanceof FSCMYKColor) {
                FSCMYKColor cmyk = (FSCMYKColor) state.strokeColor;
                _cp.setStrokingColor(cmyk.getCyan(), cmyk.getMagenta(), cmyk.getYellow(), cmyk.getBlack());
                ensureStrokeAlpha(1f);
            }
            else {
                assert(state.strokeColor instanceof FSRGBColor || state.strokeColor instanceof FSCMYKColor);
            }
        }
    }

    /**
     * The alpha to actually render with: the color's alpha, unless the
     * conformance target does not allow transparency (PDF/A-1), in which case
     * we render fully opaque and warn once.
     */
    private float effectiveAlpha(FSRGBColor color) {
        float alpha = color.getAlpha();

        if (alpha != 1f && !isTransparencyAllowed()) {
            if (!_transparencyNotAllowedWarned) {
                XRLog.log(Level.WARNING, LogMessageId.LogMessageId0Param.RENDER_ALPHA_NOT_ALLOWED_IN_PDFA1);
                _transparencyNotAllowedWarned = true;
            }
            return 1f;
        }

        return alpha;
    }

    /**
     * PDF/A-1 forbids transparency; PDF/A-2 and later allow it.
     */
    private boolean isTransparencyAllowed() {
        return _pdfAConformance == PdfRendererBuilder.PdfAConformance.NONE
                || _pdfAConformance.getPart() >= 2;
    }

    private void ensureFillAlpha(float alpha) {
        PageState state = currentState();
        if (state.fillAlpha != alpha) {
            state.fillAlpha = alpha;
            PDExtendedGraphicsState gs = _fillAlphaStates.computeIfAbsent(alpha, a -> {
                PDExtendedGraphicsState ret = new PDExtendedGraphicsState();
                ret.setNonStrokingAlphaConstant(a);
                return ret;
            });
            _cp.setExtGState(gs);
        }
    }

    private void ensureStrokeAlpha(float alpha) {
        PageState state = currentState();
        if (state.strokeAlpha != alpha) {
            state.strokeAlpha = alpha;
            PDExtendedGraphicsState gs = _strokeAlphaStates.computeIfAbsent(alpha, a -> {
                PDExtendedGraphicsState ret = new PDExtendedGraphicsState();
                ret.setStrokingAlphaConstant(a);
                return ret;
            });
            _cp.setExtGState(gs);
        }
    }

    @Override
    public PdfContentStreamAdapter getCurrentPage() {
        return _cp;
    }

    @Override
    public PDPage getPage(){
        return _page;
    }

    private void followPath(Shape s, GraphicsOperation drawType) {
        if (s == null)
            return;
        
        if (drawType == GraphicsOperation.STROKE) {
            if (!(_stroke instanceof BasicStroke)) {
                s = _stroke.createStrokedShape(s);
                followPath(s, GraphicsOperation.FILL);
                return;
            }
        }
        boolean inDeviceSpace = drawType == GraphicsOperation.CLIP;
        if (limitsRealsToPage()) {
            Shape device = inDeviceSpace ? s : _transform.createTransformedShape(s);
            if (exceedsRealLimit(device.getBounds2D(), drawType == GraphicsOperation.STROKE)) {
                // A box spanning dozens of pages reaches coordinates PDF/A-1 does not
                // allow (issue 290). Cut it down to what can show on this page; a
                // stroke becomes its outline first, so the dash phase stays intact.
                if (drawType == GraphicsOperation.STROKE) {
                    device = strokeNearPage(device);
                    drawType = GraphicsOperation.FILL;
                }
                Area clipped = new Area(device);
                clipped.intersect(new Area(pageAreaWithMargin()));
                s = clipped;
                inDeviceSpace = true;
            }
        }

        if (drawType == GraphicsOperation.STROKE) {
            setStrokeDiff(_stroke, _oldStroke);
            _oldStroke = _stroke;
            ensureStrokeColor();
        } else if (drawType == GraphicsOperation.FILL) {
            ensureFillColor();
        }
        
        PathIterator points;
        if (inDeviceSpace) {
            points = s.getPathIterator(IDENTITY);
        } else {
            points = s.getPathIterator(_transform);
        }
        float[] coords = new float[6];
        int traces = 0;
        while (!points.isDone()) {
            ++traces;
            int segtype = points.currentSegment(coords);
            normalizeY(coords);
            switch (segtype) {
            case PathIterator.SEG_CLOSE:
                _cp.closeSubpath();
                break;

            case PathIterator.SEG_CUBICTO:
                _cp.curveTo(coords[0], coords[1], coords[2], coords[3], coords[4], coords[5]);
                break;

            case PathIterator.SEG_LINETO:
                _cp.lineTo(coords[0], coords[1]);
                break;

            case PathIterator.SEG_MOVETO:
                _cp.moveTo(coords[0], coords[1]);
                break;

            case PathIterator.SEG_QUADTO:
                _cp.curveTo(coords[0], coords[1], coords[2], coords[3]);
                break;
            }
            points.next();
        }
        
        switch (drawType) {
        case FILL:
            if (traces > 0) {
                if (points.getWindingRule() == PathIterator.WIND_EVEN_ODD)
                    _cp.fillEvenOdd();
                else
                    _cp.fillNonZero();
            }
            break;
        case STROKE:
            if (traces > 0)
                _cp.stroke();
            break;
        default: // drawType==CLIP
            if (traces == 0)
                _cp.addRect(0, 0, 0, 0);
            if (points.getWindingRule() == PathIterator.WIND_EVEN_ODD)
                _cp.clipEvenOdd();
            else
                _cp.clipNonZero();
            _cp.newPath();
        }
    }

    // Dashes of one stroke outlined; issue 290's boxes, dozens of pages long,
    // have a few thousand. Beyond, only the parts near the page are outlined, and
    // if those still have more, they are outlined solid.
    private static final int MAX_OUTLINED_DASHES = 100_000;

    /**
     * The outline of the current stroke along a device space path. A dashed stroke
     * far past the page would be one shape per dash, millions for a dotted border
     * of a huge box, so then only the parts of the path near the page are outlined,
     * each with the dash phase of where it starts along the path.
     */
    private Shape strokeNearPage(Shape device) {
        BasicStroke stroke = (BasicStroke) _stroke;
        float[] dash = stroke.getDashArray();
        double period = 0;
        double dashesPerPeriod = 0;
        if (dash != null) {
            for (float d : dash) {
                period += d;
            }
            if (dash.length % 2 == 1) {
                // An odd count repeats with on and off swapped, so the pattern
                // only comes back after two rounds.
                period *= 2;
                dashesPerPeriod = dash.length;
            } else {
                dashesPerPeriod = dash.length / 2;
            }
        }
        if (!(period > 0) || !Double.isFinite(period)
                || pathLength(device) / period * dashesPerPeriod <= MAX_OUTLINED_DASHES) {
            return stroke.createStrokedShape(device);
        }

        Rectangle2D window = pageAreaWithMargin();
        double grow = stroke.getLineWidth();
        window.setRect(window.getX() - grow, window.getY() - grow,
                window.getWidth() + 2 * grow, window.getHeight() + 2 * grow);

        List<Path2D.Double> parts = new ArrayList<>();
        List<Double> starts = new ArrayList<>();
        double nearLength = 0;
        Path2D.Double part = null;
        double dist = 0;
        double startX = 0, startY = 0, curX = 0, curY = 0;
        double[] coords = new double[6];

        for (PathIterator it = new FlatteningPathIterator(device.getPathIterator(null), 0.05); !it.isDone(); it.next()) {
            int type = it.currentSegment(coords);
            if (type == PathIterator.SEG_MOVETO) {
                // Java's dashing starts over with each subpath.
                part = null;
                startX = curX = coords[0];
                startY = curY = coords[1];
                dist = 0;
                continue;
            }
            double x = type == PathIterator.SEG_CLOSE ? startX : coords[0];
            double y = type == PathIterator.SEG_CLOSE ? startY : coords[1];
            double len = Math.hypot(x - curX, y - curY);
            double[] t = clipSegment(curX, curY, x, y, window);
            if (t == null) {
                part = null;
            } else {
                double ax = curX + t[0] * (x - curX), ay = curY + t[0] * (y - curY);
                double bx = curX + t[1] * (x - curX), by = curY + t[1] * (y - curY);
                if (part == null || t[0] > 0) {
                    part = new Path2D.Double();
                    part.moveTo(ax, ay);
                    parts.add(part);
                    starts.add(dist + t[0] * len);
                }
                part.lineTo(bx, by);
                nearLength += (t[1] - t[0]) * len;
                if (t[1] < 1) {
                    part = null;
                }
            }
            dist += len;
            curX = x;
            curY = y;
        }

        // A page as large as PDF allows, or a hair-thin stroke, still has more
        // dashes near the page than are worth outlining one by one.
        boolean solid = nearLength / period * dashesPerPeriod > MAX_OUTLINED_DASHES;
        BasicStroke solidStroke = solid
                ? new BasicStroke(stroke.getLineWidth(), stroke.getEndCap(), stroke.getLineJoin(), stroke.getMiterLimit())
                : null;
        Path2D.Double result = new Path2D.Double();
        for (int i = 0; i < parts.size(); i++) {
            if (solid) {
                result.append(solidStroke.createStrokedShape(parts.get(i)), false);
            } else {
                appendStroked(result, parts.get(i), stroke, starts.get(i), period);
            }
        }
        return result;
    }

    private static void appendStroked(Path2D result, Path2D part, BasicStroke stroke, double start, double period) {
        double phase = stroke.getDashPhase();
        if (!Double.isFinite(phase)) {
            phase = 0;
        }
        phase = ((phase % period) + (start % period)) % period;
        BasicStroke from = new BasicStroke(stroke.getLineWidth(), stroke.getEndCap(), stroke.getLineJoin(),
                stroke.getMiterLimit(), stroke.getDashArray(), (float) phase);
        result.append(from.createStrokedShape(part), false);
    }

    private static double pathLength(Shape s) {
        double length = 0;
        double startX = 0, startY = 0, curX = 0, curY = 0;
        double[] coords = new double[6];
        for (PathIterator it = new FlatteningPathIterator(s.getPathIterator(null), 1); !it.isDone(); it.next()) {
            int type = it.currentSegment(coords);
            if (type == PathIterator.SEG_MOVETO) {
                startX = curX = coords[0];
                startY = curY = coords[1];
            } else {
                double x = type == PathIterator.SEG_CLOSE ? startX : coords[0];
                double y = type == PathIterator.SEG_CLOSE ? startY : coords[1];
                length += Math.hypot(x - curX, y - curY);
                curX = x;
                curY = y;
            }
        }
        return length;
    }

    /**
     * The part of the line from (x0, y0) to (x1, y1) inside r, as the parameters
     * {t0, t1} along it (Liang-Barsky), or null when none is inside.
     */
    private static double[] clipSegment(double x0, double y0, double x1, double y1, Rectangle2D r) {
        double dx = x1 - x0, dy = y1 - y0;
        double[] p = { -dx, dx, -dy, dy };
        double[] q = { x0 - r.getMinX(), r.getMaxX() - x0, y0 - r.getMinY(), r.getMaxY() - y0 };
        double t0 = 0, t1 = 1;
        for (int i = 0; i < 4; i++) {
            if (p[i] == 0) {
                if (q[i] < 0) {
                    return null;
                }
            } else {
                double t = q[i] / p[i];
                if (p[i] < 0) {
                    t0 = Math.max(t0, t);
                } else {
                    t1 = Math.min(t1, t);
                }
            }
        }
        return t0 <= t1 ? new double[] { t0, t1 } : null;
    }

    /**
     * PDF/A-1 caps real numbers at 32767 (ISO 19005-1, 6.1.12), so drawing has
     * to keep its coordinates near the page. Later parts follow PDF 1.7, which
     * has no such limit.
     */
    boolean limitsRealsToPage() {
        return _pdfAConformance != PdfRendererBuilder.PdfAConformance.NONE
                && _pdfAConformance.getPart() == 1;
    }

    float pageWidth() {
        return _page.getMediaBox().getWidth();
    }

    float pageHeight() {
        return _pageHeight;
    }

    /**
     * Whether a path with these device space (top down) bounds would write a
     * coordinate beyond the PDF/A-1 limit. Leaves some head room for a stroke's
     * width and for flattening curves.
     */
    private boolean exceedsRealLimit(Rectangle2D bounds, boolean stroke) {
        double slack = SAFE_REAL_SLACK;
        if (stroke && _stroke instanceof BasicStroke) {
            slack += ((BasicStroke) _stroke).getLineWidth();
        }
        double limit = PDFA1_MAX_REAL - slack;
        return Math.abs(bounds.getMinX()) > limit
            || Math.abs(bounds.getMaxX()) > limit
            || Math.abs(normalizeY((float) bounds.getMinY())) > limit
            || Math.abs(normalizeY((float) bounds.getMaxY())) > limit;
    }

    /**
     * The current page in device space (top down), plus a margin so nothing
     * that could show on the page is cut.
     */
    private Rectangle2D pageAreaWithMargin() {
        return new Rectangle2D.Float(
                -PAGE_CLIP_MARGIN, -PAGE_CLIP_MARGIN,
                pageWidth() + 2 * PAGE_CLIP_MARGIN, _pageHeight + 2 * PAGE_CLIP_MARGIN);
    }

    /**
     * Converts a top down unit to a bottom up PDF unit for the current page.
     */
    public float normalizeY(float y) {
        return _pageHeight - y;
    }
    
    /**
     * Converts a top down unit to a bottom up PDF unit for the specified page height.
     */
    @Override
    public float normalizeY(float y, float pageHeight) {
        return pageHeight - y;
    }

    private void normalizeY(float[] coords) {
        coords[1] = normalizeY(coords[1]);
        coords[3] = normalizeY(coords[3]);
        coords[5] = normalizeY(coords[5]);
    }

    private void setStrokeDiff(Stroke newStroke, Stroke oldStroke) {
        if (newStroke == oldStroke)
            return;
        if (!(newStroke instanceof BasicStroke))
            return;
        BasicStroke nStroke = (BasicStroke) newStroke;
        boolean oldOk = (oldStroke instanceof BasicStroke);
        BasicStroke oStroke = null;
        if (oldOk)
            oStroke = (BasicStroke) oldStroke;
        if (!oldOk || nStroke.getLineWidth() != oStroke.getLineWidth())
            _cp.setLineWidth(nStroke.getLineWidth());
        if (!oldOk || nStroke.getEndCap() != oStroke.getEndCap()) {
            switch (nStroke.getEndCap()) {
            case BasicStroke.CAP_BUTT:
                _cp.setLineCap(0);
                break;
            case BasicStroke.CAP_SQUARE:
                _cp.setLineCap(2);
                break;
            default:
                _cp.setLineCap(1);
            }
        }
        if (!oldOk || nStroke.getLineJoin() != oStroke.getLineJoin()) {
            switch (nStroke.getLineJoin()) {
            case BasicStroke.JOIN_MITER:
                _cp.setLineJoin(0);
                break;
            case BasicStroke.JOIN_BEVEL:
                _cp.setLineJoin(2);
                break;
            default:
                _cp.setLineJoin(1);
            }
        }
        if (!oldOk || nStroke.getMiterLimit() != oStroke.getMiterLimit())
            _cp.setMiterLimit(nStroke.getMiterLimit());
        boolean makeDash;
        if (oldOk) {
            if (nStroke.getDashArray() != null) {
                if (nStroke.getDashPhase() != oStroke.getDashPhase()) {
                    makeDash = true;
                } else if (!java.util.Arrays.equals(nStroke.getDashArray(), oStroke.getDashArray())) {
                    makeDash = true;
                } else
                    makeDash = false;
            } else if (oStroke.getDashArray() != null) {
                makeDash = true;
            } else
                makeDash = false;
        } else {
            makeDash = true;
        }
        if (makeDash) {
            float[] dash = nStroke.getDashArray();
            if (dash == null)
                _cp.setLineDash(new float[] {}, 0);
            else {
                _cp.setLineDash(dash, nStroke.getDashPhase());
            }
        }
    }

    @Override
    public void setStroke(Stroke s) {
        _originalStroke = s;
        this._stroke = transformStroke(s);
    }

    private Stroke transformStroke(Stroke stroke) {
        if (!(stroke instanceof BasicStroke))
            return stroke;
        BasicStroke st = (BasicStroke) stroke;
        float scale = (float) Math.sqrt(Math.abs(_transform.getDeterminant()));
        float[] dash = st.getDashArray();
        if (dash != null) {
            for (int k = 0; k < dash.length; ++k)
                dash[k] *= scale;
        }
        return new BasicStroke(st.getLineWidth() * scale, st.getEndCap(), st.getLineJoin(), st.getMiterLimit(), dash, st.getDashPhase()
                * scale);
    }
    
    @Override
    public void popClip() {
        _cp.restoreGraphics();
        popState();
        clearPageState();
    }
    
    @Override
    public void pushClip(Shape s) {
        _cp.saveGraphics();
        pushState(currentState().copy());
        
        if (s != null) {
            Shape s1 = _transform.createTransformedShape(s);
            followPath(s1, GraphicsOperation.CLIP);

            PageState state = currentState();
            Rectangle2D bounds = s1.getBounds2D();
            state.clip = state.clip == null ? bounds : state.clip.createIntersection(bounds);
        }
    }

    @Override
    public Stroke getStroke() {
        return _originalStroke;
    }
    
    @Override
    public void realizeImage(PdfBoxImage img) {
        PDImageXObject xobject;
        try {
            xobject = createImageXObject(_writer, img.getBytes(), img.getUri());
        } catch (IOException e) {
            throw new PdfContentStreamAdapter.PdfException("realizeImage", e);
        }
        img.clearBytes();
        img.setXObject(xobject);
    }

    /**
     * PDFBox embeds JPEG, PNG, GIF, BMP and TIFF images itself. An image in any other
     * format is decoded with ImageIO and embedded losslessly, so that an ImageIO plugin
     * on the classpath, such as a WebP reader, is all it takes to support that format.
     * {@link PdfBoxImage} reads the size of the image with ImageIO as well.
     */
    static PDImageXObject createImageXObject(PDDocument doc, byte[] bytes, String uri) throws IOException {
        try {
            return PDImageXObject.createFromByteArray(doc, bytes, uri);
        } catch (IllegalArgumentException notSupportedByPdfBox) {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(bytes));
            if (image == null) {
                throw new IOException("No ImageIO reader for image: " + uri, notSupportedByPdfBox);
            }
            return LosslessFactory.createFromImage(doc, image);
        }
    }

    @Override
    public void drawLinearGradient(FSLinearGradient backgroundLinearGradient, Shape bounds) {
        if (backgroundLinearGradient.getStopPoints().size() < 2 ||
            backgroundLinearGradient.getGradientLineLength() == 0f) {
            // A shading needs a ramp between two stop points and a line to run along.
            return;
        }

        paintGradient(backgroundLinearGradient.getStopPoints(), new AffineTransform(),
                part -> GradientHelper.createLinearGradient(this, getTransform(), backgroundLinearGradient, bounds, part));
    }

    @Override
    public void drawRadialGradient(FSRadialGradient gradient, Shape bounds) {
        paintGradient(gradient.getStopPoints(),
                GradientHelper.radialGradientMatrix(this, getTransform(), gradient, bounds),
                part -> GradientHelper.createRadialGradient(gradient, part));
    }

    /**
     * Fills the clip with a shading, through a mask if some of its colors are not opaque.
     *
     * @param matrix from the space of the shading to that of the page
     */
    private void paintGradient(
            List<StopPoint> stops, AffineTransform matrix, Function<GradientHelper.Part, PDShading> shading) {
        boolean alpha = FSLinearGradient.hasAlpha(stops);
        boolean masked = alpha && isTransparencyAllowed();
        if (alpha && !masked && !_gradientAlphaNotAllowedWarned) {
            XRLog.log(Level.WARNING, LogMessageId.LogMessageId0Param.RENDER_GRADIENT_ALPHA_NOT_ALLOWED_IN_PDFA1);
            _gradientAlphaNotAllowedWarned = true;
        }

        PDRectangle area = masked ? getClipOnPage() : null;
        if (masked && area == null) {
            return;
        }

        _cp.saveGraphics();
        pushState(currentState().copy());
        // The alpha of a color set before would apply to the shading as well.
        ensureFillAlpha(1f);
        if (masked) {
            try {
                _cp.setExtGState(GradientHelper.createMask(
                        _writer, shading.apply(GradientHelper.Part.ALPHA), area, matrix));
            } catch (IOException e) {
                throw new PdfContentStreamAdapter.PdfException("paintGradient", e);
            }
        }
        if (!matrix.isIdentity()) {
            _cp.applyPdfMatrix(matrix);
        }
        _cp.paintGradient(shading.apply(
                alpha && !masked ? GradientHelper.Part.ON_WHITE : GradientHelper.Part.COLOR));
        _cp.restoreGraphics();
        popState();
    }

    /**
     * The part of the page that the clip leaves, a little enlarged, or null if there is none.
     */
    private PDRectangle getClipOnPage() {
        Rectangle2D area = new Rectangle2D.Float(0, 0, pageWidth(), _pageHeight);
        Rectangle2D clip = currentState().clip;
        if (clip != null) {
            area = area.createIntersection(new Rectangle2D.Double(
                    clip.getX() - 1, clip.getY() - 1, clip.getWidth() + 2, clip.getHeight() + 2));
        }
        return area.isEmpty() ? null : new PDRectangle(
                (float) area.getX(), normalizeY((float) area.getMaxY()),
                (float) area.getWidth(), (float) area.getHeight());
    }

    /**
     * Fills the area of the shadow with its color, through a soft mask that holds the
     * coverage as a shading. PDF has no blur, but this keeps the shadow free of bitmaps.
     */
    @Override
    public void drawBlurredShadow(BlurredShadow shadow, int x, int y, FSColor color) {
        if (!isTransparencyAllowed()) {
            if (!_blurNotAllowedWarned) {
                XRLog.log(Level.WARNING, LogMessageId.LogMessageId0Param.RENDER_SHADOW_BLUR_NOT_ALLOWED_IN_PDFA1);
                _blurNotAllowedWarned = true;
            }
            return;
        }

        PDExtendedGraphicsState mask = _shadowMasks.computeIfAbsent(shadow, s -> {
            try {
                return ShadowMaskHelper.createMask(_writer, s);
            } catch (IOException e) {
                throw new PdfContentStreamAdapter.PdfException("drawBlurredShadow", e);
            }
        });

        AffineTransform toPage = new AffineTransform(getTransform());
        Rectangle2D bounds = shadow.getBounds();
        toPage.translate(x + bounds.getX(), y + bounds.getY());
        toPage.scale(bounds.getWidth(), bounds.getHeight());

        setColor(color);
        ensureFillColor();

        // The mask covers the unit square, under the transformation in effect where it is set.
        _cp.saveGraphics();
        _cp.applyPdfMatrix(normalizeMatrix(toPage));
        _cp.setExtGState(mask);
        _cp.fillRect(0, 0, 1, 1);
        _cp.restoreGraphics();
    }

    @Override
    public void drawImage(FSImage fsImage, int x, int y, boolean interpolate) {
        if (fsImage instanceof FSSVGImage) {
            // An SVG used as a CSS image: hand it back to the SVG drawer so it stays
            // vector art instead of being turned into a bitmap.
            ((FSSVGImage) fsImage).drawSVG(this, x, y);
            return;
        }

        PdfBoxImage img = (PdfBoxImage) fsImage;

        PDImageXObject xobject = img.getXObject();
		if (interpolate) {
		    // PDF/A does not support setting the interpolate flag to true.
		    if (!_pdfAConform) {
			xobject.setInterpolate(true);
		    }
		} else {
			/*
			 * Specialcase for not interpolating an image, default is to always interpolate.
			 * We must copy the image
			 */
			try {
				InputStream inputStream = xobject.getStream().getCOSObject().createRawInputStream();
				PDImageXObject cloneImage = new PDImageXObject(_writer, inputStream, COSName.FLATE_DECODE,
						xobject.getWidth(), xobject.getHeight(), xobject.getBitsPerComponent(),
						xobject.getColorSpace());
				cloneImage.setInterpolate(false);
				if (xobject.getSoftMask() != null)
					cloneImage.getCOSObject().setItem(COSName.SMASK, xobject.getSoftMask());
				inputStream.close();
				xobject = cloneImage;
			} catch (IOException e) {
				throw new RuntimeException(e);
			}
		}
        

        if (img.getOrientation() != ExifOrientation.NORMAL) {
            drawOrientedImage(xobject, img, x, y);
            return;
        }

        AffineTransform transformer = (AffineTransform) getTransform().clone();
        transformer.translate(x, y);
        transformer.translate(0, img.getHeight());
        AffineTransform normalized = normalizeMatrix(transformer);
        normalized.scale(img.getWidth(), -img.getHeight());

        double[] mx = new double[6];
        normalized.getMatrix(mx);

        _cp.drawImage(xobject, (float) mx[4], (float) mx[5], (float) mx[0],
                (float) mx[3]);
    }
    
    /**
     * Draws an image turned and mirrored as its EXIF orientation says (CSS
     * image-orientation: from-image), into the box of its shown size.
     */
    private void drawOrientedImage(PDImageXObject xobject, PdfBoxImage img, int x, int y) {
        AffineTransform transformer = (AffineTransform) getTransform().clone();
        transformer.translate(x, y);
        AffineTransform normalized = normalizeMatrix(transformer);
        // The shown box, y down...
        normalized.scale(img.getWidth(), img.getHeight());
        // ...the stored image turned into it, both as unit squares...
        normalized.concatenate(ExifOrientation.transform(img.getOrientation(), 1, 1));
        // ...and the image space of PDF, where the first row of the image is at the top.
        normalized.translate(0, 1);
        normalized.scale(1, -1);

        _cp.drawImage(xobject, new Matrix(normalized));
    }

    @Override
    public void drawPdfAsImage(PDFormXObject _srcObject, Rectangle contentBounds, float intrinsicWidth, float intrinsicHeight) {
        // We start with the page margins...
        AffineTransform af = AffineTransform.getTranslateInstance(
                getTransform().getTranslateX(),
                (_pageHeight) - getTransform().getTranslateY());
        
        // Then the x and y of this object...
        af.translate(contentBounds.getX() / _dotsPerPoint, -(contentBounds.getY() / _dotsPerPoint));

        // Scale to the desired height and width...
        AffineTransform scale = ReplacedElementScaleHelper.createScaleTransform(_dotsPerPoint, contentBounds, intrinsicWidth / _dotsPerPoint, intrinsicHeight / _dotsPerPoint);

        if (scale != null) {
            af.concatenate(scale);
        }
        
        // And take into account the height of the drawn feature...
        // And yes these transforms were all determined by trial and error!
        af.translate(0, -((intrinsicHeight / _dotsPerPoint)));
            
        _cp.saveGraphics();
        _cp.applyPdfMatrix(af);
        _cp.drawXForm(_srcObject);
        _cp.restoreGraphics();
    }

    @Override
    public float getDotsPerPoint() {
        return _dotsPerPoint;
    }

    @Override
    public void start(Document doc) {
        _bmManager = new PdfBoxBookmarkManager(doc, _writer, _sharedContext, _dotsPerPoint, this);
        _linkManager = new PdfBoxFastLinkManager(_sharedContext, _dotsPerPoint, _root, this);
        _namedDestinationManager = new PdfBoxNamedDestinationManager(_writer, _sharedContext, _dotsPerPoint, this);
        loadMetadata(doc);
        
        if (_pdfUaConform) {
            _pdfUa = new PdfBoxAccessibilityHelper(this, _root, doc);
        }
    }

    @Override
    public void finish(RenderingContext c, Box root) {
        if (_pdfUa != null) {
            _pdfUa.finishPdfUa();
        }

        // Bookmarks must come after PDF/UA structual tree creation
        // because bookmarks link to structual elements in the tree.
        _bmManager.loadBookmarks();
        _bmManager.writeOutline(c, root);

        // Also need access to the structure tree.
		processControls(c);
        _linkManager.processLinks(_pdfUa);
        _namedDestinationManager.processNamedDestinations(c, root);
        
        if (_pdfUa != null) {
            _pdfUa.finishNumberTree();
        }
    }
    
    @Override
    public int getPageRefY(Box box) {
        if (box instanceof InlineLayoutBox) {
            InlineLayoutBox iB = (InlineLayoutBox) box;
            return iB.getAbsY() + iB.getBaseline();
        } else {
            return box.getAbsY();
        }
    }

    // Metadata methods
    // Methods to load and search a document's metadata

    /**
     * Appends a name/content metadata pair to this output device. A name or
     * content value of null will be ignored.
     * 
     * @param name
     *            the name of the metadata element to add.
     */
    @Override
    public void addMetadata(String name, String value) {
        if ((name != null) && (value != null)) {
            Metadata m = new Metadata(name, value);
            _metadata.add(m);
        }
    }

    /**
     * Searches the metadata name/content pairs of the current document and
     * returns the content value from the first pair with a matching name. The
     * search is case insensitive.
     * 
     * @param name
     *            the metadata element name to locate.
     * @return the content value of the first found metadata element; otherwise
     *         null.
     */
    @Override
    public String getMetadataByName(String name) {
        if (name != null) {
            for (Metadata m : _metadata) {
                if ((m != null) && m.getName().equalsIgnoreCase(name)) {
                    return m.getContent();
                }
            }
        }
        return null;
    }

    /**
     * Searches the metadata name/content pairs of the current document and
     * returns any content values with a matching name in an ArrayList. The
     * search is case insensitive.
     * 
     * @param name
     *            the metadata element name to locate.
     * @return an ArrayList with matching content values; otherwise an empty
     *         list.
     */
    @Override
    public List<String> getMetadataListByName(String name) {
        List<String> result = new ArrayList<>();
        if (name != null) {
            for (Metadata m : _metadata) {
                if ((m != null) && m.getName().equalsIgnoreCase(name)) {
                    result.add(m.getContent());
                }
            }
        }
        return result;
    }

    /**
     * Locates and stores all metadata values in the document head that contain
     * name/content pairs. If there is no pair with a name of "title", any
     * content in the title element is saved as a "title" metadata item.
     * 
     * @param doc
     *            the Document level node of the parsed xhtml file.
     */
    private void loadMetadata(Document doc) {
        Element head = DOMUtil.getChild(doc.getDocumentElement(), "head");
        if (head != null) {
            List<Element> l = DOMUtil.getChildren(head, "meta");
            if (l != null) {
                for (Element e : l) {
                    String name = e.getAttribute("name");
                    if (name != null) { // ignore non-name metadata data
                        String content = e.getAttribute("content");
                        Metadata m = new Metadata(name, content);
                        _metadata.add(m);
                    }
                }
            }
            // If there is no title meta data attribute, use the document title.
            String title = getMetadataByName("title");
            if (title == null) {
                Element t = DOMUtil.getChild(head, "title");
                if (t != null) {
                    title = DOMUtil.getText(t).trim();
                    Metadata m = new Metadata("title", title);
                    _metadata.add(m);
                }
            }
        }
    }

    /**
     * @return All metadata entries
     */
    @Override
    public List<Metadata> getMetadata() {
        return _metadata;
    }

    @Override
    public SharedContext getSharedContext() {
        return _sharedContext;
    }

    @Override
    public void setSharedContext(SharedContext sharedContext) {
        _sharedContext = sharedContext;
        sharedContext.getCss().setSupportCMYKColors(true);
    }

    @Override
    public void setRoot(Box root) {
        _root = root;
    }

    @Override
    public int getStartPageNo() {
        return _startPageNo;
    }

    @Override
    public void setStartPageNo(int startPageNo) {
        _startPageNo = startPageNo;
    }

    @Override
    public void drawSelection(RenderingContext c, InlineText inlineText) {
        throw new UnsupportedOperationException();
    }

    @Override
    public boolean isSupportsCMYKColors() {
        return true;
    }

    @Override
    public void drawWithGraphics(float x, float y, float width, float height, OutputDeviceGraphicsDrawer renderer) {
        drawWithGraphics(x, y, width, height, null, renderer);
    }

    @Override
    public void drawWithGraphics(float x, float y, float width, float height, Object reuseKey, OutputDeviceGraphicsDrawer renderer) {
        PDFormXObject alreadyDrawn = reuseKey != null ? _reusableForms.get(reuseKey) : null;

        if (alreadyDrawn != null) {
            // Drawn before, so stamp that form again rather than adding a second copy of the
            // very same artwork to the document. This is what keeps a repeating SVG
            // background from growing the PDF by one full copy of the image per tile.
            placeXForm(x, y, height, alreadyDrawn);
            return;
        }

        PDFormXObject xFormObject = createXForm(width, height, renderer);

        if (reuseKey != null) {
            _reusableForms.put(reuseKey, xFormObject);
        }

        placeXForm(x, y, height, xFormObject);
    }

    private PDFormXObject createXForm(float width, float height, OutputDeviceGraphicsDrawer renderer) {
        try {
            // The size given here is the BBox of the form, so anything drawn outside it is
            // clipped away. Keep it fractional: truncating to whole pixels shaves the last
            // sliver off artwork sized in units that do not land on a pixel, such as 5mm.
            PdfBoxGraphics2D pdfBoxGraphics2D = new PdfBoxGraphics2D(_writer, width, height);
			/*
			 * Create and set the fontTextDrawer to perform the font mapping.
			 */
            if (_fontTextDrawer == null) {
                _fontTextDrawer = new PositionedTextDrawer(_sharedContext) {
                    @Override
                    protected PDFont mapFont(Font font, IFontTextDrawerEnv env) {
                        FontSpecification spec = new FontSpecification();
                        spec.size = font.getSize();
                        spec.families = new String[] { font.getFamily() };
                        spec.fontStyle = IdentValue.NORMAL;
                        spec.fontWeight = IdentValue.NORMAL;
                        spec.variant = IdentValue.NORMAL;
                        if ((font.getStyle() & Font.BOLD) == Font.BOLD) {
                            spec.fontWeight = IdentValue.FONT_WEIGHT_700;
                        }
                        if ((font.getStyle() & Font.ITALIC) == Font.ITALIC) {
                            spec.fontStyle = IdentValue.ITALIC;
                        }
                        PdfBoxFSFont fsFont = (PdfBoxFSFont) getSharedContext().getFontResolver()
                                .resolveFont(getSharedContext(), spec);
                        FontDescription fontDescription = fsFont.getFontDescriptions().get(0);
						/*
						 * Detect the default fallback value
						 */
                        if (fsFont.getFontDescriptions().size() == 1) {
                            if (fontDescription.getFont().getName().equals("Times-Roman")
                                    && !(font.getFamily().equals("Times New Roman"))) {
								/*
								 * We did not find the font, this is the generic default fallback font.
								 * So use the vectorized text shapes.
								 */
                                return null;
                            }
                        }
                        return fontDescription.getFont();
                    }
                };
            }
            pdfBoxGraphics2D.setFontTextDrawer(_fontTextDrawer);
            pdfBoxGraphics2D.setDrawControl(NonUniformStrokeDrawControl.INSTANCE);

            /*
             * Do rendering
             */
            renderer.render(pdfBoxGraphics2D);
            /*
             * Dispose to close the XStream
             */
            pdfBoxGraphics2D.dispose();

            /*
             * We convert from 72dpi of the Graphics2D device to our 96dpi
             * using the output matrix of the XForm object.
             * FIXME: Probably want to make this configurable.
             */
            PDFormXObject xFormObject = pdfBoxGraphics2D.getXFormObject();
            xFormObject.setMatrix(AffineTransform.getScaleInstance(72f / 96f, 72f / 96f));

            return xFormObject;
        }
        catch(IOException e){
            throw new RuntimeException("Error while drawing on Graphics2D", e);
        }
    }

    private void placeXForm(float x, float y, float height, PDFormXObject xFormObject) {
        /*
         * Adjust the y to take into account that the y passed to placeXForm below
         * refers to the bottom left of the object while we were passed in y the
         * position of the top left corner.
         * FIXME: Make DPI conversion configurable (as above).
         */
        y += (height) * _dotsPerPoint * (72f / 96f);

        /*
         * Use the page transform to convert from _dotsPerPoint units to
         * PDF units. Also takes care of page margins.
         */
        Point2D p = new Point2D.Float(x, y);
        Point2D pResult = new Point2D.Float();
        _transform.transform(p, pResult);

        /*
         * And then stamp it
         */
        _cp.placeXForm((float) pResult.getX(), _pageHeight - (float) pResult.getY(), xFormObject);
    }

    @Override
    public List<PagePosition<Box>> findPagePositionsByID(CssContext c, Pattern pattern) {
        Map<String, Box> idMap = _sharedContext.getIdMap();
        if (idMap == null) {
            return Collections.emptyList();
        }

        return
        idMap.entrySet()
             .stream()
             .filter(entry -> pattern.matcher(entry.getKey()).find())
             .map(entry -> calcPDFPagePosition(c, entry.getKey(), entry.getValue()))
             .filter(Objects::nonNull)
             .sorted(Comparator.comparing(PagePosition<Box>::getPageNo))
             .collect(Collectors.toList());
    }

    private PagePosition<Box> calcPDFPagePosition(CssContext c, String id, Box box) {
        PageBox page = _root.getLayer().getLastPage(c, box);
        if (page == null) {
            return null;
        }

        float x = box.getAbsX() + page.getMarginBorderPadding(c, CalculatedStyle.LEFT);
        float y = (page.getBottom() - (box.getAbsY() + box.getHeight())) + page.getMarginBorderPadding(c, CalculatedStyle.BOTTOM);
        x /= _dotsPerPoint;
        y /= _dotsPerPoint;

        return new PagePosition<Box>(
                id, box, page.getPageNo(), x, y, box.getEffectiveWidth() / _dotsPerPoint, box.getHeight() / _dotsPerPoint);
    }

    @Override
    public void setRenderingContext(RenderingContext result) {
        _renderingContext = result;
    }

    @Override
    public void setBidiReorderer(BidiReorderer reorderer) {
        _reorderer = reorderer;
    }
    
    @Override
    public void setPaint(Paint paint) {
        if (paint instanceof Color) {
            Color c = (Color) paint;
            this.setColor(new FSRGBColor(c.getRed(), c.getGreen(), c.getBlue()));
        } else {
            XRLog.log(Level.WARNING, LogMessageId.LogMessageId1Param.RENDER_UNKNOWN_PAINT, paint.getClass().getCanonicalName());
        }
    }

    @Override
    public boolean isPDF() {
        return true;
    }

    /**
     * Perform any internal cleanup needed
     */
    @Override
    public void close() {
        OpenUtil.closeQuietly(_fontTextDrawer);
    }

    private AffineTransform normalizeTransform(AffineTransform transform) {
        double[] mx = new double[6];
        transform.getMatrix(mx);
        mx[4] /= _dotsPerPoint;
        mx[5] /= _dotsPerPoint;
        return new AffineTransform(mx);
    }

    @Override
    public void pushTransformLayer(AffineTransform transform) {
        _cp.saveGraphics();
        pushState(currentState().copy());
        AffineTransform normalized = normalizeTransform(transform);
        _cp.applyPdfMatrix(normalized);

        AffineTransform ctm = new AffineTransform(currentState().ctm);
        ctm.concatenate(normalized);
        currentState().ctm = ctm;
    }

    /**
     * Opens a transparency group: what is painted until {@link #popOpacity()} goes
     * into a form XObject, which is then drawn at this opacity as one whole. Painting
     * each part at the opacity instead would let overlapping parts show through each
     * other. Under PDF/A-1, which forbids transparency, the content is painted opaque.
     */
    @Override
    public void pushOpacity(float opacity) {
        if (!isTransparencyAllowed()) {
            if (!_opacityNotAllowedWarned) {
                XRLog.log(Level.WARNING, LogMessageId.LogMessageId0Param.RENDER_OPACITY_NOT_ALLOWED_IN_PDFA1);
                _opacityNotAllowedWarned = true;
            }
            _opacityGroups.push(Optional.empty());
            return;
        }

        AffineTransform ctm = currentState().ctm;
        Rectangle2D bounds;
        try {
            // The page, in the coordinates the group's content is painted in.
            PDRectangle media = _page.getMediaBox();
            bounds = ctm.createInverse().createTransformedShape(new Rectangle2D.Float(
                    media.getLowerLeftX(), media.getLowerLeftY(), media.getWidth(), media.getHeight())).getBounds2D();
        } catch (NoninvertibleTransformException e) {
            // Nothing painted under this transform shows.
            bounds = new Rectangle2D.Float();
        }

        PDAppearanceStream form = new PDAppearanceStream(_writer);
        form.setBBox(new PDRectangle((float) bounds.getMinX(), (float) bounds.getMinY(),
                (float) bounds.getWidth(), (float) bounds.getHeight()));
        form.setResources(new PDResources());

        COSDictionary group = new COSDictionary();
        group.setItem(COSName.TYPE, COSName.GROUP);
        group.setItem(COSName.S, COSName.TRANSPARENCY);
        group.setBoolean(COSName.I, true);
        form.getCOSObject().setItem(COSName.GROUP, group);

        PDPageContentStream stream;
        try {
            stream = new PDPageContentStream(_writer, form);
        } catch (IOException e) {
            throw new PdfContentStreamAdapter.PdfException("pushOpacity", e);
        }

        _opacityGroups.push(Optional.of(new OpacityGroup(_cp, form, opacity)));
        _cp = new PdfContentStreamAdapter(stream);

        // The form starts with the default graphics state, under the transformation
        // in effect where it is drawn.
        PageState state = new PageState();
        state.ctm = ctm;
        pushState(state);
        clearPageState();

        if (_pdfUa != null) {
            _pdfUa.startGroup(_cp, form);
        }
    }

    @Override
    public void popOpacity() {
        Optional<OpacityGroup> open = _opacityGroups.pop();
        if (!open.isPresent()) {
            return;
        }
        OpacityGroup group = open.get();

        if (_pdfUa != null) {
            _pdfUa.endGroup();
        }

        _cp.closeContent();
        popState();
        _cp = group.outer;

        PDExtendedGraphicsState alpha = _groupAlphaStates.computeIfAbsent(group.opacity, a -> {
            PDExtendedGraphicsState gs = new PDExtendedGraphicsState();
            gs.setNonStrokingAlphaConstant(a);
            gs.setStrokingAlphaConstant(a);
            return gs;
        });

        _cp.saveGraphics();
        _cp.setExtGState(alpha);
        _cp.drawXForm(group.form);
        _cp.restoreGraphics();
        clearPageState();
    }

    @Override
    public void popTransformLayer() {
        _cp.restoreGraphics();
        popState();
        clearPageState();
    }
    
    @Override
    public boolean isFastRenderer() {
        return true;
    }
    
    private void clearPageState() {
        _oldStroke = null;
    }

    @Override
    public Object startStructure(StructureType type, Box box) {
        if (_pdfUa != null) {
            return _pdfUa.startStructure(type, box);
        }
        return null;
    }

    @Override
    public void endStructure(Object token) {
        if (_pdfUa != null) {
            _pdfUa.endStructure(token);
        }
    }

    void setDisplayListContainer(DisplayListContainer dlc) {
        if (_pdfUa != null) {
            _pdfUa.setDisplayListContainer(dlc);
        }
    }
}
