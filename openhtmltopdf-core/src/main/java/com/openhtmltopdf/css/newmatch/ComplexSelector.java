package com.openhtmltopdf.css.newmatch;

import java.util.List;

import org.w3c.dom.Node;

import com.openhtmltopdf.css.extend.AttributeResolver;
import com.openhtmltopdf.css.extend.TreeResolver;

/**
 * A complex selector inside a functional pseudo-class, such as the arguments of
 * :is(), :where(), :not(), :has() and :nth-child(An+B of S). Unlike the selectors
 * of a rule, which the {@link Matcher} follows down the document, it is matched
 * from its subject (the rightmost compound) back to the left.
 */
public class ComplexSelector {
    public static final int DESCENDANT = 0;
    public static final int CHILD = 1;
    public static final int NEXT_SIBLING = 2;
    public static final int SUBSEQUENT_SIBLING = 3;

    /** The compound selectors, left to right; each without chained or sibling selectors. */
    private final List<Selector> compounds;
    /** The combinator before each compound but the first. */
    private final List<Integer> combinators;
    /**
     * For a relative selector (:has()), the combinator between the anchor element and
     * the first compound; -1 otherwise.
     */
    private final int relativeCombinator;
    /** See {@link #canBacktrack()}. */
    private final boolean backtracks;

    public ComplexSelector(List<Selector> compounds, List<Integer> combinators, int relativeCombinator) {
        this.compounds = compounds;
        this.combinators = combinators;
        this.relativeCombinator = relativeCombinator;
        this.backtracks = canBacktrack();
    }

    /**
     * @return whether matching is memoized. A relative selector (its results kept
     * for one anchor) is when it may backtrack: two combinators, the leading one
     * included, that look at all ancestors or all previous siblings. Any other
     * selector (its results kept for the document) is when it has one: each
     * element would look at all its previous siblings again, time with the square
     * of the siblings. Both are when selectors are nested left of the last
     * compound. Otherwise matching is linear.
     */
    private boolean canBacktrack() {
        int searching = relativeCombinator == DESCENDANT || relativeCombinator == SUBSEQUENT_SIBLING ? 1 : 0;
        for (int c : combinators) {
            if (c == DESCENDANT || c == SUBSEQUENT_SIBLING) {
                searching++;
            }
        }
        if (searching >= (relativeCombinator < 0 ? 1 : 2)) {
            return true;
        }
        for (int i = 0; i < compounds.size() - 1; i++) {
            if (compounds.get(i).hasSelectorArguments()) {
                return true;
            }
        }
        return false;
    }

    public int getSpecificityB() {
        return compounds.stream().mapToInt(Selector::getSpecificityB).sum();
    }

    public int getSpecificityC() {
        return compounds.stream().mapToInt(Selector::getSpecificityC).sum();
    }

    public int getSpecificityD() {
        return compounds.stream().mapToInt(Selector::getSpecificityD).sum();
    }

    /**
     * @return whether element matches this (not relative) selector.
     */
    public boolean matches(Object element, AttributeResolver attRes, TreeResolver treeRes) {
        if (!backtracks) {
            return matchesAt(null, compounds.size() - 1, element, null, attRes, treeRes);
        }
        MatchMemo memo = MatchMemo.begin();
        try {
            return matchesAt(memo, compounds.size() - 1, element, null, attRes, treeRes);
        } finally {
            memo.end();
        }
    }

    /**
     * @return whether some element relative to anchor, as the leading combinator
     * says, matches this relative selector.
     */
    public boolean matchesRelativeTo(Object anchor, AttributeResolver attRes, TreeResolver treeRes) {
        if (!(anchor instanceof Node)) {
            return false;
        }
        // The results depend on the anchor, and no later match asks about the same
        // anchor again (the selector the :has() is in keeps its result), so they are
        // kept for this match only: in the memo of the document they added up to the
        // number of anchors times the elements each looked at. Selectors nested in
        // the compounds still use the memo of the match in progress.
        if (!backtracks) {
            return matchesRelativeTo(null, anchor, attRes, treeRes);
        }
        MatchMemo current = MatchMemo.begin();
        try {
            return matchesRelativeTo(new MatchMemo(current), anchor, attRes, treeRes);
        } finally {
            current.end();
        }
    }

    private boolean matchesRelativeTo(MatchMemo memo, Object anchor, AttributeResolver attRes, TreeResolver treeRes) {
        if (relativeCombinator == DESCENDANT || relativeCombinator == CHILD) {
            return anyInSubtree(memo, ((Node) anchor).getFirstChild(), anchor, attRes, treeRes);
        }
        for (Node sibling = ((Node) anchor).getNextSibling(); sibling != null; sibling = sibling.getNextSibling()) {
            if (matchesInSubtree(memo, sibling, anchor, attRes, treeRes)) {
                return true;
            }
        }
        return false;
    }

    private boolean anyInSubtree(MatchMemo memo, Node first, Object anchor, AttributeResolver attRes, TreeResolver treeRes) {
        for (Node n = first; n != null; n = n.getNextSibling()) {
            if (matchesInSubtree(memo, n, anchor, attRes, treeRes)) {
                return true;
            }
        }
        return false;
    }

    private boolean matchesInSubtree(MatchMemo memo, Node node, Object anchor, AttributeResolver attRes, TreeResolver treeRes) {
        if (node.getNodeType() != Node.ELEMENT_NODE) {
            return false;
        }
        if (matchesAt(memo, compounds.size() - 1, node, anchor, attRes, treeRes)) {
            return true;
        }
        return anyInSubtree(memo, node.getFirstChild(), anchor, attRes, treeRes);
    }

    /**
     * Whether element matches compound index and everything left of it, kept in
     * the memo if there is one. For a relative selector, anchor is the element
     * the leftmost compound must be in relation to.
     */
    private boolean matchesAt(MatchMemo memo, int index, Object element, Object anchor, AttributeResolver attRes, TreeResolver treeRes) {
        if (memo == null) {
            return matchesAtUncached(null, index, element, anchor, attRes, treeRes);
        }
        return memo.matches(this, index, element, anchor,
                e -> matchesAtUncached(memo, index, e, anchor, attRes, treeRes));
    }

    private boolean matchesAtUncached(MatchMemo memo, int index, Object element, Object anchor, AttributeResolver attRes, TreeResolver treeRes) {
        if (!compounds.get(index).matches(element, attRes, treeRes)) {
            return false;
        }

        if (index == 0) {
            return anchor == null || related(memo, index, relativeCombinator, element, anchor, treeRes,
                    candidate -> candidate == anchor);
        }

        return related(memo, index, combinators.get(index - 1), element, anchor, treeRes,
                candidate -> matchesAt(memo, index - 1, candidate, anchor, attRes, treeRes));
    }

    /**
     * @return whether an element in the relation the combinator names to element (its
     * parent, an ancestor, its previous sibling, a previous sibling) passes the test.
     */
    private boolean related(MatchMemo memo, int index, int combinator, Object element, Object anchor,
                            TreeResolver treeRes, MatchMemo.Test test) {
        switch (combinator) {
        case CHILD: {
            Object parent = treeRes.getParentElement(element);
            return parent != null && test.test(parent);
        }
        case NEXT_SIBLING: {
            Object sibling = treeRes.getPreviousSiblingElement(element);
            return sibling != null && test.test(sibling);
        }
        case SUBSEQUENT_SIBLING:
            if (memo != null) {
                return memo.anyPreviousSibling(this, index, element, anchor, treeRes, test);
            }
            for (Object s = treeRes.getPreviousSiblingElement(element); s != null; s = treeRes.getPreviousSiblingElement(s)) {
                if (test.test(s)) {
                    return true;
                }
            }
            return false;
        default:
            if (memo != null) {
                return memo.exists(this, index, element, anchor, treeRes::getParentElement, test);
            }
            for (Object p = treeRes.getParentElement(element); p != null; p = treeRes.getParentElement(p)) {
                if (test.test(p)) {
                    return true;
                }
            }
            return false;
        }
    }

    public void toCSS(StringBuilder sb) {
        if (relativeCombinator > DESCENDANT) {
            sb.append(combinatorText(relativeCombinator));
        }
        for (int i = 0; i < compounds.size(); i++) {
            if (i > 0) {
                int c = combinators.get(i - 1);
                sb.append(c == DESCENDANT ? " " : combinatorText(c));
            }
            compounds.get(i).toCSS(sb, java.util.Collections.emptySet());
        }
    }

    private static String combinatorText(int combinator) {
        switch (combinator) {
        case CHILD: return " > ";
        case NEXT_SIBLING: return " + ";
        case SUBSEQUENT_SIBLING: return " ~ ";
        default: return " ";
        }
    }
}
