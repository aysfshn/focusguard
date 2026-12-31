package app.focusguard;

import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.List;

/**
 * ALL UI-detection rules live here. If Instagram/YouTube change their UI,
 * only the constants below need updating. Unknown ids/labels are simply ignored.
 */
final class Rules {
    private Rules() {}

    static final String IG = "com.instagram.android";
    static final String YT = "com.google.android.youtube";

    // ---- Instagram ----
    static final String[] IG_REELS_TAB_ID = {"clips_tab"};
    static final String[] IG_REELS_TAB_LABEL = {"Reels"};
    static final String[] IG_HOME_TAB_ID = {"feed_tab"};
    static final String[] IG_HOME_TAB_LABEL = {"Home", "Ana Sayfa"};
    /** Vertical pager of the full-screen reel viewer. */
    static final String[] IG_REEL_PAGER_ID = {"clips_viewer_view_pager"};

    // ---- YouTube ----
    static final String[] YT_SHORTS_TAB_LABEL = {"Shorts"};
    static final String[] YT_HOME_TAB_LABEL = {"Home", "Ana Sayfa"};
    /** Vertical pager / container of the Shorts player across YouTube versions. */
    static final String[] YT_SHORTS_PAGER_ID = {
            "reel_recycler",
            "shorts_recycler",
            "reel_watch_fragment_root",
            "reel_player_page_container"
    };
    /** Stable per-video metadata view ids inside a Shorts page (used as fallback page identity). */
    static final String[] YT_SHORTS_META_ID = {
            "reel_player_title",
            "reel_main_title",
            "reel_channel_bar",
            "reel_player_header"
    };

    /** Bottom-bar labels are only accepted below this fraction of the window height. */
    static final float BOTTOM_BAR_FROM = 0.78f;

    // ---- helpers ----

    /** First visible node matching any of the view ids. */
    static AccessibilityNodeInfo byId(AccessibilityNodeInfo root, String pkg, String[] ids) {
        if (root == null || ids == null) return null;
        for (String id : ids) {
            List<AccessibilityNodeInfo> l = root.findAccessibilityNodeInfosByViewId(pkg + ":id/" + id);
            if (l == null) continue;
            for (AccessibilityNodeInfo n : l) if (n != null && n.isVisibleToUser()) return n;
        }
        return null;
    }

    /** Name of the first matching visible view id (for diagnostics), or null. */
    static String matchedId(AccessibilityNodeInfo root, String pkg, String[] ids) {
        if (root == null || ids == null) return null;
        for (String id : ids) {
            List<AccessibilityNodeInfo> l = root.findAccessibilityNodeInfosByViewId(pkg + ":id/" + id);
            if (l == null) continue;
            for (AccessibilityNodeInfo n : l) if (n != null && n.isVisibleToUser()) return id;
        }
        return null;
    }

    /** True if the node itself (or a close ancestor) has one of the given pager view ids. */
    static boolean isPager(AccessibilityNodeInfo src, String pkg, String[] ids) {
        if (src == null || ids == null) return false;
        AccessibilityNodeInfo n = src;
        for (int depth = 0; depth < 3 && n != null; depth++, n = n.getParent()) {
            String rid = n.getViewIdResourceName();
            if (rid != null) {
                for (String id : ids) {
                    if (rid.equals(pkg + ":id/" + id)) return true;
                }
            }
        }
        return false;
    }

    /** First visible node whose text/description matches one of the labels (optionally bottom bar only). */
    static AccessibilityNodeInfo byLabel(AccessibilityNodeInfo root, String[] labels, boolean bottomOnly) {
        if (root == null || labels == null) return null;
        Rect rb = new Rect(), nb = new Rect();
        root.getBoundsInScreen(rb);
        int minTop = rb.top + (int) (rb.height() * BOTTOM_BAR_FROM);
        for (String label : labels) {
            List<AccessibilityNodeInfo> l = root.findAccessibilityNodeInfosByText(label);
            if (l == null) continue;
            for (AccessibilityNodeInfo n : l) {
                if (n == null || !n.isVisibleToUser()) continue;
                if (!matchesLabel(n.getText(), label) && !matchesLabel(n.getContentDescription(), label)) continue;
                if (bottomOnly) {
                    n.getBoundsInScreen(nb);
                    if (nb.isEmpty() || nb.top < minTop) continue;
                }
                return n;
            }
        }
        return null;
    }

    /**
     * Exact match OR TalkBack/badge prefix match (e.g. "Shorts, 5 sekmeden 2.'si" or "Shorts: yeni").
     * Space-separated sentences like "Shorts komik videolar" are intentionally excluded.
     */
    private static boolean matchesLabel(CharSequence a, String b) {
        if (a == null) return false;
        String s = a.toString().trim();
        if (s.equalsIgnoreCase(b)) return true;
        if (s.length() > b.length() && s.regionMatches(true, 0, b, 0, b.length())) {
            char next = s.charAt(b.length());
            return next == ',' || next == ':' || next == '.' || next == '(' || next == '\n';
        }
        return false;
    }

    /** Is the bottom tab (found by id, else by label) currently selected? */
    static final int ABSENT = -1, VISIBLE = 0, SELECTED = 1;

    /** Bottom tab node (by id, else by label in the bottom bar), or null. */
    static AccessibilityNodeInfo tab(AccessibilityNodeInfo root, String pkg, String[] ids, String[] labels) {
        AccessibilityNodeInfo n = ids == null ? null : byId(root, pkg, ids);
        if (n == null && labels != null) n = byLabel(root, labels, true);
        return n;
    }

    /** True if the clicked node is in the bottom bar. */
    static boolean inBottomBar(AccessibilityNodeInfo root, AccessibilityNodeInfo clicked) {
        if (root == null || clicked == null) return false;
        Rect rb = new Rect(), cb = new Rect();
        root.getBoundsInScreen(rb);
        clicked.getBoundsInScreen(cb);
        return !cb.isEmpty() && cb.top >= rb.top + (int) (rb.height() * BOTTOM_BAR_FROM);
    }

    /** True if the clicked node is (or contains, or is inside) the given tab. */
    static boolean same(AccessibilityNodeInfo clicked, AccessibilityNodeInfo tab) {
        if (clicked == null || tab == null) return false;
        Rect cb = new Rect(), tb = new Rect();
        clicked.getBoundsInScreen(cb);
        tab.getBoundsInScreen(tb);
        return !cb.isEmpty() && !tb.isEmpty() && Rect.intersects(cb, tb);
    }

    /** Bottom tab (found by id, else by label): ABSENT, VISIBLE (not selected) or SELECTED. */
    static int tabState(AccessibilityNodeInfo root, String pkg, String[] ids, String[] labels) {
        AccessibilityNodeInfo n = tab(root, pkg, ids, labels);
        if (n == null) return ABSENT;
        if (isNodeSelected(n)) return SELECTED;
        // Check children (up to depth 2)
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo c = n.getChild(i);
            if (c == null) continue;
            if (isNodeSelected(c)) return SELECTED;
            for (int j = 0; j < c.getChildCount(); j++) {
                AccessibilityNodeInfo gc = c.getChild(j);
                if (gc != null && isNodeSelected(gc)) return SELECTED;
            }
        }
        // Check ancestors (up to 4 levels; YouTube PivotBar may mark a non-clickable wrapper selected)
        AccessibilityNodeInfo p = n.getParent();
        for (int i = 0; i < 4 && p != null; i++, p = p.getParent()) {
            if (isNodeSelected(p)) return SELECTED;
        }
        return VISIBLE;
    }

    private static boolean isNodeSelected(AccessibilityNodeInfo n) {
        if (n.isSelected() || n.isChecked()) return true;
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            CharSequence sd = n.getStateDescription();
            if (sd != null) {
                String s = sd.toString().toLowerCase();
                if (s.contains("selected") || s.contains("seçili")) return true;
            }
        }
        return false;
    }

    /** Clicks the node or its nearest clickable ancestor. */
    static boolean click(AccessibilityNodeInfo n) {
        for (int i = 0; i < 5 && n != null; i++, n = n.getParent()) {
            if (n.isClickable()) return n.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        }
        return false;
    }

    /**
     * Identity of the page currently filling the pager (0 = unknown). Changes when user swipes to another item.
     * Prefers RecyclerView CollectionItemInfo rowIndex (immune to ViewHolder recycling and like/pause toggles),
     * then stable metadata text / handle, then node hashCode.
     */
    static int pageKey(AccessibilityNodeInfo pager, String pkg) {
        if (pager == null) return 0;
        Rect pb = new Rect(), cb = new Rect();
        pager.getBoundsInScreen(pb);
        long pagerArea = (long) pb.width() * pb.height();
        if (pagerArea <= 0) return 0;

        AccessibilityNodeInfo bestNode = null;
        long bestArea = 0;
        for (int i = 0; i < pager.getChildCount(); i++) {
            AccessibilityNodeInfo c = pager.getChild(i);
            if (c == null) continue;
            c.getBoundsInScreen(cb);
            if (!cb.intersect(pb)) continue;
            long area = (long) cb.width() * cb.height();
            if (area > bestArea) {
                bestArea = area;
                bestNode = c;
            }
        }
        // Ignore until one page clearly dominates (avoids noise mid-animation).
        if (bestNode == null || bestArea * 10L < pagerArea * 5L) return 0;

        // 1. CollectionItemInfo rowIndex (most reliable for RecyclerView / ViewPager2)
        AccessibilityNodeInfo.CollectionItemInfo ci = bestNode.getCollectionItemInfo();
        if (ci != null && ci.getRowIndex() >= 0) {
            return 0x10000000 ^ ((ci.getRowIndex() + 1) * 31);
        }

        // 2. Stable YouTube Shorts metadata (title / channel bar) when ViewHolder is recycled without CollectionItemInfo
        if (YT.equals(pkg)) {
            int meta = stableTextHash(bestNode, pkg, YT_SHORTS_META_ID);
            if (meta != 0) return 0x20000000 ^ meta;
            int handle = handleHash(bestNode, 45);
            if (handle != 0) return 0x30000000 ^ handle;
        }

        // 3. Fallback: node identity
        int h = bestNode.hashCode();
        return h == 0 ? 1 : h;
    }

    private static int stableTextHash(AccessibilityNodeInfo root, String pkg, String[] ids) {
        StringBuilder sb = new StringBuilder();
        for (String id : ids) {
            AccessibilityNodeInfo n = byId(root, pkg, new String[]{id});
            if (n == null) continue;
            CharSequence t = n.getText();
            if (t == null || t.length() == 0) t = n.getContentDescription();
            if (t != null && t.length() > 0) sb.append(t).append('|');
        }
        if (sb.length() == 0) return 0;
        int h = sb.toString().hashCode();
        return h == 0 ? 1 : h;
    }

    /** Looks for a creator "@handle" text/description inside the active Shorts page (bounded traversal). */
    private static int handleHash(AccessibilityNodeInfo root, int maxNodes) {
        java.util.ArrayDeque<AccessibilityNodeInfo> q = new java.util.ArrayDeque<>();
        q.add(root);
        int seen = 0;
        while (!q.isEmpty() && seen++ < maxNodes) {
            AccessibilityNodeInfo n = q.poll();
            if (n == null) continue;
            String h = extractHandle(n.getText());
            if (h == null) h = extractHandle(n.getContentDescription());
            if (h != null) {
                int code = h.hashCode();
                return code == 0 ? 1 : code;
            }
            int cnt = Math.min(n.getChildCount(), 12);
            for (int i = 0; i < cnt; i++) {
                AccessibilityNodeInfo c = n.getChild(i);
                if (c != null) q.add(c);
            }
        }
        return 0;
    }

    private static String extractHandle(CharSequence cs) {
        if (cs == null) return null;
        String s = cs.toString().trim();
        if (s.length() >= 3 && s.charAt(0) == '@' && !s.contains(" ")) return s;
        return null;
    }
}
