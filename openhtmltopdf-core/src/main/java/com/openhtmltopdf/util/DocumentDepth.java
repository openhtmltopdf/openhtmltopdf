package com.openhtmltopdf.util;

import org.w3c.dom.Document;
import org.w3c.dom.Node;

/**
 * Checks how deep the elements of a document are nested, against
 * {@link com.openhtmltopdf.outputdevice.helper.RenderLimits#getMaxDocumentDepth()}.
 * Style and layout recurse with the nesting, so a deep document would overflow the stack.
 * Older JDKs' XML parsers have no depth limit, and a DOM built elsewhere never had one.
 */
public final class DocumentDepth {
    private DocumentDepth() {
    }

    /**
     * Throws a {@link LimitExceededException} if elements of the document are nested more
     * than <code>maxDepth</code> deep, the root element being 1. Walked without recursion,
     * for the same reason.
     */
    public static void check(Document doc, int maxDepth) {
        Node node = doc == null ? null : doc.getDocumentElement();
        int depth = 1;

        while (node != null) {
            if (depth > maxDepth) {
                throw new LimitExceededException(
                    "The document is nested more than " + maxDepth + " elements deep");
            }

            Node child = firstElement(node.getFirstChild());
            if (child != null) {
                node = child;
                depth++;
                continue;
            }

            // Up until there is a next element.
            while (node != null) {
                Node next = firstElement(node.getNextSibling());
                if (next != null) {
                    node = next;
                    break;
                }
                depth--;
                node = depth < 1 ? null : node.getParentNode();
            }
        }
    }

    private static Node firstElement(Node node) {
        while (node != null && node.getNodeType() != Node.ELEMENT_NODE) {
            node = node.getNextSibling();
        }
        return node;
    }
}
