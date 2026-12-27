package com.openhtmltopdf.css.newmatch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import com.openhtmltopdf.css.constants.CSSName;
import com.openhtmltopdf.css.extend.AttributeResolver;
import com.openhtmltopdf.css.extend.lib.DOMTreeResolver;
import com.openhtmltopdf.css.parser.CSSParser;
import com.openhtmltopdf.css.sheet.PropertyDeclaration;
import com.openhtmltopdf.css.sheet.StylesheetInfo;

/**
 * Work and memory of selector matching over many siblings, counted rather than
 * timed: steps through the tree and kept results.
 */
public class MatchMemoLimitsTest {
    /** Counts the steps to parents and previous siblings, and the element name tests. */
    private static final class CountingTreeResolver extends DOMTreeResolver {
        long steps;

        @Override
        public Object getParentElement(Object element) {
            steps++;
            return super.getParentElement(element);
        }

        @Override
        public Object getPreviousSiblingElement(Object element) {
            steps++;
            return super.getPreviousSiblingElement(element);
        }

        @Override
        public boolean matchesElement(Object element, String namespaceURI, String name) {
            steps++;
            return super.matchesElement(element, namespaceURI, name);
        }
    }

    private static final AttributeResolver ATT_RES = new AttributeResolver() {
        @Override public String getAttributeValue(Object e, String attrName) {
            return ((Element) e).hasAttribute(attrName) ? ((Element) e).getAttribute(attrName) : null;
        }
        @Override public String getAttributeValue(Object e, String namespaceURI, String attrName) {
            return getAttributeValue(e, attrName);
        }
        @Override public String getClass(Object e) { return getAttributeValue(e, "class"); }
        @Override public String getID(Object e) { return getAttributeValue(e, "id"); }
        @Override public String getNonCssStyling(Object e) { return null; }
        @Override public String getElementStyling(Object e) { return null; }
        @Override public String getLang(Object e) { return null; }
        @Override public boolean isLink(Object e) { return false; }
        @Override public boolean isVisited(Object e) { return false; }
        @Override public boolean isHover(Object e) { return false; }
        @Override public boolean isActive(Object e) { return false; }
        @Override public boolean isFocus(Object e) { return false; }
        @Override public boolean isMarker(Object e) { return false; }
    };

    private static Matcher matcher(String css, CountingTreeResolver treeRes) {
        try {
            return new Matcher(treeRes, ATT_RES, null, Collections.singletonList(
                    new CSSParser((uri, message) -> fail(message))
                            .parseStylesheet("test://css", StylesheetInfo.AUTHOR, new StringReader(css))), "print");
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    /** A root with count children named name. */
    private static Document flat(String name, int count) {
        Document doc = newDocument();
        Element root = doc.createElement("r");
        doc.appendChild(root);
        for (int i = 0; i < count; i++) {
            root.appendChild(doc.createElement(name));
        }
        return doc;
    }

    private static Document newDocument() {
        try {
            return DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static String spacing(Matcher m, Element e) {
        PropertyDeclaration pd = m.getCascadedStyle(e, false).propertyByName(CSSName.LETTER_SPACING);
        return pd == null ? null : pd.getValue().getCssText();
    }

    /** Styles every element; returns the steps taken. */
    private static long styleAll(Matcher m, CountingTreeResolver treeRes, Document doc) {
        treeRes.steps = 0;
        NodeList all = doc.getElementsByTagName("*");
        for (int i = 0; i < all.getLength(); i++) {
            m.getCascadedStyle(all.item(i), false);
        }
        return treeRes.steps;
    }

    /**
     * The results of a :has() depend on its anchor. Kept in the memo of the
     * document, they added up to the anchors times the siblings each looked at.
     */
    @Test(timeout = 10_000)
    public void testHasResultsNotKeptForDocument() {
        CountingTreeResolver treeRes = new CountingTreeResolver();
        Matcher m = matcher("div:has(~ i ~ i ~ i) { letter-spacing: 1px }", treeRes);
        int n = 400;
        styleAll(m, treeRes, flat("div", n));
        assertTrue("kept " + m.memoSize(), m.memoSize() <= 4 * n);
    }

    /**
     * The combinator before the first compound of :has() was not counted, so
     * :has(~ a ~ b) was taken as linear and not memoized: each anchor looked at
     * all siblings before every candidate.
     */
    @Test(timeout = 10_000)
    public void testHasLeadingCombinatorMemoized() {
        CountingTreeResolver treeRes = new CountingTreeResolver();
        Matcher m = matcher("div:has(~ a ~ b) { letter-spacing: 1px }", treeRes);
        int n = 200;
        Document doc = flat("a", n);
        for (int i = 0; i < n; i++) {
            doc.getDocumentElement().appendChild(doc.createElement("div"));
        }
        doc.getDocumentElement().appendChild(doc.createElement("b"));
        long steps = styleAll(m, treeRes, doc);
        assertTrue("steps " + steps, steps <= 10L * n * n);
    }

    /**
     * A subsequent-sibling combinator looked at all previous siblings of every
     * element, and with :is() or :has() in the sibling compound evaluated it anew
     * for each: time with the cube of the siblings.
     */
    @Test(timeout = 10_000)
    public void testSubsequentSiblingMemoized() {
        int n = 400;
        String[] selectors = {
            "i ~ b",
            ":is(i ~ b)",
            "b:is(i ~ b) ~ b",
            "b:has(> i) ~ b",
        };
        for (String selector : selectors) {
            CountingTreeResolver treeRes = new CountingTreeResolver();
            Matcher m = matcher(selector + " { letter-spacing: 1px }", treeRes);
            long steps = styleAll(m, treeRes, flat("b", n));
            assertTrue(selector + ": steps " + steps, steps <= 20L * n);
        }
        // :has() with a sibling combinator looks at the siblings after each anchor,
        // but no longer anew for each element after the anchor.
        CountingTreeResolver treeRes = new CountingTreeResolver();
        Matcher m = matcher("b:has(~ i) ~ b { letter-spacing: 1px }", treeRes);
        long steps = styleAll(m, treeRes, flat("b", n));
        assertTrue("steps " + steps, steps <= 2L * n * n);
    }

    /**
     * A result was kept per rule and sibling, so many rules with a
     * subsequent-sibling combinator or :nth-child(of) filled the heap.
     */
    @Test(timeout = 60_000)
    public void testResultsNotKeptPerRuleAndSibling() {
        int n = 1000;
        String[] selectors = {
            ".z# ~ b",
            ":is(.z#) ~ b",
            "b:nth-child(1 of .z#, b)",
        };
        for (String selector : selectors) {
            StringBuilder css = new StringBuilder();
            for (int i = 0; i < n; i++) {
                css.append(selector.replace("#", "" + i)).append(" { letter-spacing: 1px }\n");
            }
            CountingTreeResolver treeRes = new CountingTreeResolver();
            Matcher m = matcher(css.toString(), treeRes);
            Document doc = flat("i", n);
            doc.getDocumentElement().appendChild(doc.createElement("b"));
            styleAll(m, treeRes, doc);
            assertTrue(selector + ": kept " + m.memoSize(), m.memoSize() <= 10 * n);
        }
    }

    /** The results that are kept per element are bounded. */
    @Test(timeout = 60_000)
    public void testKeptResultsBounded() {
        int n = 1000;
        StringBuilder css = new StringBuilder();
        for (int i = 0; i < n; i++) {
            css.append("b:is(.z").append(i).append(" b) { letter-spacing: 1px }\n");
        }
        CountingTreeResolver treeRes = new CountingTreeResolver();
        Matcher m = matcher(css.toString(), treeRes);
        styleAll(m, treeRes, flat("b", n));
        assertTrue("kept " + m.memoSize(), m.memoSize() <= MatchMemo.MAX_RESULTS);
    }

    /** Sibling combinators and :nth-child(of), in any order of asking, against a search by hand. */
    @Test
    public void testSiblingsAgainstBruteForce() {
        String[] selectors = {
            ".a ~ .b",
            ".a ~ .b ~ .c",
            ":is(.a ~ .b) ~ .c",
            ".c:is(.a ~ .b ~ *)",
            ".b:nth-child(2 of .a, .b)",
            ".b:nth-child(even of .a ~ *)",
        };
        Random rnd = new Random(20261227L);
        for (String selector : selectors) {
            int matched = 0;
            for (int tree = 0; tree < 60; tree++) {
                Document doc = newDocument();
                Element root = doc.createElement("r");
                doc.appendChild(root);
                int count = tree % 10 == 0 ? 200 : rnd.nextInt(12);
                for (int i = 0; i < count; i++) {
                    Element e = doc.createElement("p");
                    if (rnd.nextDouble() < (count > 100 ? 0.05 : 0.6)) {
                        e.setAttribute("class", CLASSES[rnd.nextInt(CLASSES.length)]);
                    }
                    root.appendChild(e);
                }
                List<Element> all = children(root);
                List<Element> order = new ArrayList<>(all);
                Collections.shuffle(order, rnd);
                Matcher m = matcher(selector + " { letter-spacing: 1px }", new CountingTreeResolver());
                for (Element e : order) {
                    boolean expected = siblingsByHand(selector, all, all.indexOf(e));
                    assertEquals(selector + " at " + all.indexOf(e), expected ? "1px" : null, spacing(m, e));
                    if (expected) {
                        matched++;
                    }
                }
            }
            assertTrue(selector + " never matched", matched > 0);
        }
    }

    private static boolean siblingsByHand(String selector, List<Element> all, int at) {
        Element e = all.get(at);
        List<Element> before = all.subList(0, at);
        switch (selector) {
        case ".a ~ .b":
            return is(e, "b") && before.stream().anyMatch(s -> is(s, "a"));
        case ".a ~ .b ~ .c":
        case ":is(.a ~ .b) ~ .c":
        case ".c:is(.a ~ .b ~ *)":
            return is(e, "c") && before.stream().anyMatch(s -> siblingsByHand(".a ~ .b", all, all.indexOf(s)));
        case ".b:nth-child(2 of .a, .b)":
            return is(e, "b") && before.stream().filter(s -> is(s, "a") || is(s, "b")).count() == 1;
        case ".b:nth-child(even of .a ~ *)": {
            long passing = all.subList(0, at + 1).stream()
                    .filter(s -> all.subList(0, all.indexOf(s)).stream().anyMatch(t -> is(t, "a"))).count();
            return is(e, "b") && passing > 0 && passing % 2 == 0;
        }
        default:
            throw new AssertionError(selector);
        }
    }

    /** Restyling an element after the document changed matches it anew. */
    @Test
    public void testRestyleForgetsResults() {
        CountingTreeResolver treeRes = new CountingTreeResolver();
        Matcher m = matcher("i ~ a ~ b { letter-spacing: 1px }", treeRes);
        Document doc = flat("a", 3);
        Element b = doc.createElement("b");
        doc.getDocumentElement().appendChild(b);
        assertNull(spacing(m, b));

        doc.getDocumentElement().insertBefore(doc.createElement("i"), doc.getDocumentElement().getFirstChild());
        PropertyDeclaration pd = m.getCascadedStyle(b, true).propertyByName(CSSName.LETTER_SPACING);
        assertEquals("1px", pd == null ? null : pd.getValue().getCssText());
    }

    /** :has() with combinators, matched with the memo, against a search by hand. */
    @Test
    public void testHasAgainstBruteForce() {
        String[] selectors = {
            ".a:has(~ .b ~ .c)",
            ".a:has(~ .b + .c)",
            ".a:has(+ .b ~ .c)",
            ".a:has(.b .c)",
            ".a:has(> .b ~ .c)",
            ".a:has(.b ~ .c)",
        };
        Random rnd = new Random(20261221L);
        for (String selector : selectors) {
            int matched = 0;
            for (int tree = 0; tree < 40; tree++) {
                Document doc = newDocument();
                Element root = doc.createElement("r");
                doc.appendChild(root);
                grow(doc, root, rnd, 0);
                Matcher m = matcher(selector + " { letter-spacing: 1px }", new CountingTreeResolver());
                NodeList all = doc.getElementsByTagName("*");
                for (int i = 0; i < all.getLength(); i++) {
                    Element e = (Element) all.item(i);
                    boolean expected = is(e, "a") && hasByHand(selector, e);
                    assertEquals(selector + " at element " + i, expected ? "1px" : null, spacing(m, e));
                    if (expected) {
                        matched++;
                    }
                }
            }
            assertTrue(selector + " never matched", matched > 0);
        }
    }

    private static boolean hasByHand(String selector, Element anchor) {
        switch (selector) {
        case ".a:has(~ .b ~ .c)":
            for (Element b : following(anchor)) {
                if (is(b, "b") && following(b).stream().anyMatch(c -> is(c, "c"))) {
                    return true;
                }
            }
            return false;
        case ".a:has(~ .b + .c)":
            for (Element b : following(anchor)) {
                List<Element> after = following(b);
                if (is(b, "b") && !after.isEmpty() && is(after.get(0), "c")) {
                    return true;
                }
            }
            return false;
        case ".a:has(+ .b ~ .c)": {
            List<Element> after = following(anchor);
            return !after.isEmpty() && is(after.get(0), "b")
                    && following(after.get(0)).stream().anyMatch(c -> is(c, "c"));
        }
        case ".a:has(.b .c)":
            for (Element b : descendants(anchor)) {
                if (is(b, "b") && descendants(b).stream().anyMatch(c -> is(c, "c"))) {
                    return true;
                }
            }
            return false;
        case ".a:has(> .b ~ .c)":
            for (Element b : children(anchor)) {
                if (is(b, "b") && following(b).stream().anyMatch(c -> is(c, "c"))) {
                    return true;
                }
            }
            return false;
        case ".a:has(.b ~ .c)":
            for (Element b : descendants(anchor)) {
                if (is(b, "b") && following(b).stream().anyMatch(c -> is(c, "c"))) {
                    return true;
                }
            }
            return false;
        default:
            throw new AssertionError(selector);
        }
    }

    private static boolean is(Element e, String cls) {
        return (" " + e.getAttribute("class") + " ").contains(" " + cls + " ");
    }

    private static List<Element> following(Element e) {
        List<Element> result = new ArrayList<>();
        for (Node n = e.getNextSibling(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element) {
                result.add((Element) n);
            }
        }
        return result;
    }

    private static List<Element> children(Element e) {
        List<Element> result = new ArrayList<>();
        for (Node n = e.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element) {
                result.add((Element) n);
            }
        }
        return result;
    }

    private static List<Element> descendants(Element e) {
        List<Element> result = new ArrayList<>();
        NodeList all = e.getElementsByTagName("*");
        for (int i = 0; i < all.getLength(); i++) {
            result.add((Element) all.item(i));
        }
        return result;
    }

    private static final String[] CLASSES = { "a", "b", "c", "a b", "b c", "a c" };

    private static void grow(Document doc, Element parent, Random rnd, int depth) {
        if (depth >= 4) {
            return;
        }
        int count = rnd.nextInt(6);
        for (int i = 0; i < count; i++) {
            Element e = doc.createElement(rnd.nextBoolean() ? "p" : "span");
            if (rnd.nextDouble() < 0.7) {
                e.setAttribute("class", CLASSES[rnd.nextInt(CLASSES.length)]);
            }
            parent.appendChild(e);
            grow(doc, e, rnd, depth + 1);
        }
    }
}
