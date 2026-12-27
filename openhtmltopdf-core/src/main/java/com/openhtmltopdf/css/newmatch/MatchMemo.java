/*
 * {{{ header & license
 * Copyright (c) 2026 openhtmltopdf contributors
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
package com.openhtmltopdf.css.newmatch;

import com.openhtmltopdf.css.extend.TreeResolver;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Results of matching the parts of a selector at elements. A selector with
 * several descendant or subsequent-sibling combinators, or with :is(), :not() or
 * :nth-child(An+B of S) nested in it, tried every combination of ancestors or
 * siblings: time exponential in the selector. With the results kept, each part
 * is matched at each element once.
 *
 * <p>The memo of the outermost match in progress on this thread is shared by
 * all nested ones; {@link #begin()} and {@link #end()} bracket each. The
 * {@link Matcher} keeps one for the document, as the tree does not change while
 * it matches.</p>
 *
 * <p>Previous siblings are looked at from the first one on, and only how far that
 * got is kept, per selector part and parent: a result per sibling added up to the
 * rules of the style sheet times the siblings. What is kept is bounded. Beyond
 * that it is forgotten and worked out again when needed.</p>
 */
final class MatchMemo {
    private static final ThreadLocal<MatchMemo> CURRENT = new ThreadLocal<>();

    /** The most results kept, at about 100 bytes each. */
    static final int MAX_RESULTS = 500_000;
    /** The most memory for sibling scans, in longs. */
    static final int MAX_SCAN_COST = 8_000_000;
    /** The size of a scan without its bits, in longs. */
    private static final int SCAN_COST = 16;

    private final Map<Key, Boolean> results = new HashMap<>();
    private final Map<Key, Scan> scans = new HashMap<>();
    private long scanCost;
    /** The place of each element among its siblings, for those asked about. */
    private final Map<Object, Place> places;
    private int depth;

    MatchMemo() {
        this.places = new IdentityHashMap<>();
    }

    /** A memo with results of its own, for the same document as other. */
    MatchMemo(MatchMemo other) {
        this.places = other.places;
    }

    /**
     * @return the memo of the match in progress, or a new one; to be closed with
     * {@link #end()} in a finally block.
     */
    static MatchMemo begin() {
        return begin(null);
    }

    /**
     * @return the memo of the match in progress, else keep (or a new one if null);
     * to be closed with {@link #end()} in a finally block.
     */
    static MatchMemo begin(MatchMemo keep) {
        MatchMemo memo = CURRENT.get();
        if (memo == null) {
            memo = keep != null ? keep : new MatchMemo();
            CURRENT.set(memo);
        }
        memo.depth++;
        return memo;
    }

    /** Forgets all results, as after the document changed. */
    void clear() {
        results.clear();
        scans.clear();
        scanCost = 0;
        places.clear();
    }

    /** @return how many results are kept. */
    int size() {
        return results.size() + scans.size();
    }

    private void keep(Key key, boolean result) {
        if (results.size() >= MAX_RESULTS) {
            results.clear();
        }
        results.put(key, result);
    }

    void end() {
        if (--depth == 0) {
            CURRENT.remove();
        }
    }

    interface Test {
        boolean test(Object element);
    }

    interface Step {
        /** The next element to look at, as the parent, or null. */
        Object next(Object element);
    }

    /**
     * @return whether test passes for element, remembered under part and index.
     */
    boolean matches(Object part, int index, Object element, Object anchor, Test test) {
        Key key = new Key(part, index, element, anchor);
        Boolean known = results.get(key);
        if (known != null) {
            return known;
        }
        boolean result = test.test(element);
        keep(key, result);
        return result;
    }

    /**
     * @return whether test passes for some element reached from start by one or
     * more steps, remembered under part and index for start and every element on
     * the way, so that a later question from one of them is answered at once.
     * Walks without recursion, as there may be many ancestors.
     */
    boolean exists(Object part, int index, Object start, Object anchor, Step step, Test test) {
        // Kept apart from the results of matches() for the same part and index.
        int existsIndex = -1 - index;
        List<Key> path = new ArrayList<>();
        boolean result;
        Object element = start;
        while (true) {
            Key key = new Key(part, existsIndex, element, anchor);
            Boolean known = results.get(key);
            if (known != null) {
                result = known;
                break;
            }
            path.add(key);
            Object next = step.next(element);
            if (next == null) {
                result = false;
                break;
            }
            if (test.test(next)) {
                result = true;
                break;
            }
            element = next;
        }
        for (Key key : path) {
            keep(key, result);
        }
        return result;
    }

    /**
     * @return whether test passes for some previous sibling of element. If anchor
     * is a sibling too, only it and those after it are looked at: the parts of a
     * relative selector match nothing before its anchor. Test is called at most
     * once per sibling for the same part, index and anchor.
     */
    boolean anyPreviousSibling(Object part, int index, Object element, Object anchor, TreeResolver treeRes, Test test) {
        Place place = place(element, treeRes);
        Scan scan = scan(new Key(part, index, place.siblings, anchor));
        if (scan.next == 0 && anchor != null) {
            Place from = place(anchor, treeRes);
            if (from.siblings == place.siblings) {
                scan.next = from.position;
            }
        }
        while (scan.firstPassed < 0 && scan.next < place.position) {
            if (test.test(place.siblings.get(scan.next))) {
                scan.firstPassed = scan.next;
            }
            scan.next++;
        }
        return scan.firstPassed >= 0 && scan.firstPassed < place.position;
    }

    /**
     * @return the position, from 1, of element among those of its siblings that
     * pass the test; 0 if it does not pass itself. Test is called at most once per
     * sibling for the same part.
     */
    int positionAmongPassing(Object part, Object element, TreeResolver treeRes, Test test) {
        Place place = place(element, treeRes);
        Scan scan = scan(new Key(part, 0, place.siblings, null));
        while (scan.next <= place.position) {
            boolean passed = test.test(place.siblings.get(scan.next));
            scanCost += scan.add(passed);
        }
        return scan.passed(place.position) ? scan.countTo(place.position) : 0;
    }

    private Scan scan(Key key) {
        Scan scan = scans.get(key);
        if (scan == null) {
            if (scanCost >= MAX_SCAN_COST) {
                scans.clear();
                scanCost = 0;
            }
            scan = new Scan();
            scans.put(key, scan);
            scanCost += SCAN_COST;
        }
        return scan;
    }

    private Place place(Object element, TreeResolver treeRes) {
        Place place = places.get(element);
        if (place != null) {
            return place;
        }
        List<Object> path = new ArrayList<>();
        Object e = element;
        while (e != null && (place = places.get(e)) == null) {
            path.add(e);
            e = treeRes.getPreviousSiblingElement(e);
        }
        List<Object> siblings = place != null ? place.siblings : new ArrayList<>();
        for (int i = path.size() - 1; i >= 0; i--) {
            place = new Place(siblings, siblings.size());
            siblings.add(path.get(i));
            places.put(path.get(i), place);
        }
        return place;
    }

    private static final class Place {
        /** The siblings from the first on, as far as they were asked about. */
        final List<Object> siblings;
        final int position;

        Place(List<Object> siblings, int position) {
            this.siblings = siblings;
            this.position = position;
        }
    }

    /** How far the siblings were tested for a selector part, and what was found. */
    private static final class Scan {
        private static final long[] NONE = {};
        private static final int[] NO_COUNTS = {};

        /** The position of the next sibling to test. */
        int next;
        /** The position of the first sibling that passed, or -1. */
        int firstPassed = -1;

        // For positionAmongPassing() only: a bit per sibling, and how many passed
        // before each 64 of them.
        private long[] bits = NONE;
        private int[] countBefore = NO_COUNTS;

        /** Adds the result for the next sibling; returns the longs allocated. */
        int add(boolean passed) {
            int word = next >> 6;
            int allocated = 0;
            if (word == bits.length) {
                int length = Math.max(1, word * 2);
                allocated = (length - word) * 3 / 2;
                bits = Arrays.copyOf(bits, length);
                countBefore = Arrays.copyOf(countBefore, length);
            }
            if ((next & 63) == 0 && word > 0) {
                countBefore[word] = countBefore[word - 1] + Long.bitCount(bits[word - 1]);
            }
            if (passed) {
                bits[word] |= 1L << (next & 63);
            }
            next++;
            return allocated;
        }

        boolean passed(int position) {
            return (bits[position >> 6] & (1L << (position & 63))) != 0;
        }

        /** @return how many siblings up to and including position passed. */
        int countTo(int position) {
            int word = position >> 6;
            return countBefore[word] + Long.bitCount(bits[word] & (-1L >>> (63 - (position & 63))));
        }
    }

    /** Identity of the selector part and the elements (or list of siblings), and the index. */
    private static final class Key {
        private final Object part;
        private final int index;
        private final Object element;
        private final Object anchor;

        Key(Object part, int index, Object element, Object anchor) {
            this.part = part;
            this.index = index;
            this.element = element;
            this.anchor = anchor;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Key)) {
                return false;
            }
            Key k = (Key) o;
            return part == k.part && index == k.index && element == k.element && anchor == k.anchor;
        }

        @Override
        public int hashCode() {
            int h = System.identityHashCode(part);
            h = 31 * h + index;
            h = 31 * h + System.identityHashCode(element);
            return 31 * h + System.identityHashCode(anchor);
        }
    }
}
