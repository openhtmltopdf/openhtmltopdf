package com.openhtmltopdf.pdfboxout;

import org.w3c.dom.Element;
import org.w3c.dom.Node;

import com.openhtmltopdf.css.constants.CSSName;
import com.openhtmltopdf.css.constants.IdentValue;
import com.openhtmltopdf.css.style.CalculatedStyle;
import com.openhtmltopdf.layout.SharedContext;

/**
 * The content of a closed <code>details</code> element as plain text, one line for each
 * block. It has no boxes, so this goes by the display property of its elements.
 */
final class DetailsText {
    private final SharedContext context;
    private final Element summary;
    private final StringBuilder text = new StringBuilder();
    /** What goes before the next word: nothing, a space or a line break. */
    private String separator = "";

    private DetailsText(SharedContext context, Element summary) {
        this.context = context;
        this.summary = summary;
    }

    static String of(Element details, Element summary, SharedContext context) {
        DetailsText result = new DetailsText(context, summary);
        result.addChildren(details);
        return result.text.toString();
    }

    private void addChildren(Element parent) {
        for (Node child = parent.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child.getNodeType() == Node.TEXT_NODE || child.getNodeType() == Node.CDATA_SECTION_NODE) {
                addText(child.getNodeValue());
            } else if (child.getNodeType() == Node.ELEMENT_NODE && child != summary) {
                addElement((Element) child);
            }
        }
    }

    private void addElement(Element element) {
        CalculatedStyle style = context.getStyle(element);
        if (style.isIdent(CSSName.DISPLAY, IdentValue.NONE)) {
            return;
        }

        String name = element.getNodeName();
        if ("br".equals(name)) {
            separate("\n");
            return;
        } else if ("img".equals(name)) {
            addText(element.getAttribute("alt"));
            return;
        }

        String around = style.isInline() || style.isInlineBlock() ? "" : style.isTableCell() ? " " : "\n";
        separate(around);
        addChildren(element);
        separate(around);
    }

    private void separate(String with) {
        if (!"\n".equals(separator) && !with.isEmpty()) {
            separator = with;
        }
    }

    private void addText(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == ' ' || c == '\n' || c == '\t' || c == '\r' || c == '\f') {
                separate(" ");
            } else {
                if (text.length() > 0) {
                    text.append(separator);
                }
                separator = "";
                text.append(c);
            }
        }
    }
}
