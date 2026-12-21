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

import java.util.ArrayList;
import java.util.HashMap;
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
 */
final class MatchMemo {
    private static final ThreadLocal<MatchMemo> CURRENT = new ThreadLocal<>();

    private final Map<Key, Object> results = new HashMap<>();
    private int depth;

    MatchMemo() {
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
    }

    /** @return how many results are kept. */
    int size() {
        return results.size();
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
        /** The next element to look at: the parent or the previous sibling, or null. */
        Object next(Object element);
    }

    /**
     * @return whether test passes for element, remembered under part and index.
     */
    boolean matches(Object part, int index, Object element, Object anchor, Test test) {
        Key key = new Key(part, index, element, anchor);
        Object known = results.get(key);
        if (known != null) {
            return (Boolean) known;
        }
        boolean result = test.test(element);
        results.put(key, result);
        return result;
    }

    /**
     * @return whether test passes for some element reached from start by one or
     * more steps, remembered under part and index for start and every element on
     * the way, so that a later question from one of them is answered at once.
     * Walks without recursion, as there may be many ancestors or siblings.
     */
    boolean exists(Object part, int index, Object start, Object anchor, Step step, Test test) {
        // Kept apart from the results of matches() for the same part and index.
        int existsIndex = -1 - index;
        List<Key> path = new ArrayList<>();
        boolean result;
        Object element = start;
        while (true) {
            Key key = new Key(part, existsIndex, element, anchor);
            Object known = results.get(key);
            if (known != null) {
                result = (Boolean) known;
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
            results.put(key, result);
        }
        return result;
    }

    /**
     * @return how many elements reached from start by one or more steps pass the
     * test, remembered as {@link #exists} does.
     */
    int count(Object part, int index, Object start, Step step, Test test) {
        int countIndex = -1 - index;
        List<Key> path = new ArrayList<>();
        List<Boolean> passed = new ArrayList<>();
        int total = 0;
        Object element = start;
        while (true) {
            Key key = new Key(part, countIndex, element, null);
            Object known = results.get(key);
            if (known != null) {
                total = (Integer) known;
                break;
            }
            path.add(key);
            Object next = step.next(element);
            if (next == null) {
                break;
            }
            passed.add(test.test(next));
            element = next;
        }
        // Back from the end of the walk: each element counts those after it.
        for (int i = path.size() - 1; i >= 0; i--) {
            if (i < passed.size() && passed.get(i)) {
                total++;
            }
            results.put(path.get(i), total);
        }
        return total;
    }

    /** Identity of the selector part and the elements, and the index. */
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
