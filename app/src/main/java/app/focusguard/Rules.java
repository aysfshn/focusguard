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
    /** Normalized (normTr) substrings matching the Shorts shelf "⋮" menu button. */
    static final String[] YT_SHELF_MENU_DESC = {
            "diğer seçenek", "diger secenek", "daha fazla seçenek", "daha fazla secenek",
            "seçenek", "secenek", "işlem menü", "islem menu", "menü", "menu",
            "more option", "more action", "action menu", "option"
    };
    /** Normalized (normTr) substrings matching a direct hide/close button on the Shorts shelf header. */
    static final String[] YT_SHELF_HIDE_DESC = {
            "kapat", "gizle", "daha az", "ilgilenmiyorum",
            "close", "hide", "dismiss", "not interested", "fewer"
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

    /** Turkish-safe lowercase normalization (handles İ, I, ı and combining dot). */
    private static String normTr(CharSequence cs) {
        if (cs == null) return "";
        return cs.toString()
                .replace('\u0130', 'i')
                .replace('I', 'i')
                .replace('\u0131', 'i')
                .toLowerCase(java.util.Locale.ROOT)
                .replace("\u0307", "")
                .trim();
    }

    /** True if the node covers most of the window (avoids mistaking a feed shelf for the full-screen player). */
    static boolean isFullScreen(AccessibilityNodeInfo root, AccessibilityNodeInfo node) {
        if (root == null || node == null) return false;
        Rect rb = new Rect(), nb = new Rect();
        root.getBoundsInScreen(rb);
        node.getBoundsInScreen(nb);
        return rb.width() > 0 && rb.height() > 0 && !nb.isEmpty()
                && nb.width() * 100L >= rb.width() * 75L
                && nb.height() * 100L >= rb.height() * 50L;
    }

    /** Header action button on a YouTube Home Shorts shelf ("⋮" menu or direct hide/close button). */
    static final class ShelfAction {
        final AccessibilityNodeInfo node;
        final boolean directHide;

        ShelfAction(AccessibilityNodeInfo node, boolean directHide) {
            this.node = node;
            this.directHide = directHide;
        }
    }

    /**
     * Locates a Shorts shelf header on YouTube Home and returns its right-edge action button.
     * Sets outStatus[0] (when non-empty) to a short Turkish diagnostic string.
     */
    static ShelfAction findShortsShelfAction(AccessibilityNodeInfo root, String[] outStatus) {
        if (root == null) {
            setStatus(outStatus, "pencere yok");
            return null;
        }
        Rect rb = new Rect();
        root.getBoundsInScreen(rb);
        if (rb.width() <= 0 || rb.height() <= 0) {
            setStatus(outStatus, "boyut yok");
            return null;
        }

        int minTop = rb.top + (int) (rb.height() * 0.05f);
        int maxBottom = rb.top + (int) (rb.height() * BOTTOM_BAR_FROM);
        int headerMaxLeft = rb.left + (int) (rb.width() * 0.40f);
        int headerMaxRight = rb.left + (int) (rb.width() * 0.70f);
        int btnMinCenterX = rb.left + (int) (rb.width() * 0.72f);
        int rowTol = Math.max((int) (rb.height() * 0.04f), 48);
        int maxBtnW = (int) (rb.width() * 0.22f);
        int maxBtnH = (int) (rb.height() * 0.10f);

        java.util.ArrayList<AccessibilityNodeInfo> headers = new java.util.ArrayList<>();
        Rect hb = new Rect();
        List<AccessibilityNodeInfo> found = root.findAccessibilityNodeInfosByText("Shorts");
        if (found != null) {
            for (AccessibilityNodeInfo h : found) {
                if (isShortsHeader(h, rb, minTop, maxBottom, headerMaxLeft, headerMaxRight, hb)) {
                    headers.add(h);
                }
            }
        }
        if (headers.isEmpty()) {
            // Fallback BFS for contentDescription-only Litho headers missed by findAccessibilityNodeInfosByText.
            java.util.ArrayDeque<AccessibilityNodeInfo> q = new java.util.ArrayDeque<>();
            q.add(root);
            int seen = 0;
            while (!q.isEmpty() && seen++ < 150) {
                AccessibilityNodeInfo n = q.poll();
                if (n == null) continue;
                if (isShortsHeader(n, rb, minTop, maxBottom, headerMaxLeft, headerMaxRight, hb)) {
                    headers.add(n);
                    if (headers.size() >= 3) break;
                }
                int cnt = Math.min(n.getChildCount(), 16);
                for (int i = 0; i < cnt; i++) {
                    AccessibilityNodeInfo c = n.getChild(i);
                    if (c != null) q.add(c);
                }
            }
        }

        boolean sawHeader = !headers.isEmpty();
        ShelfAction directHideCandidate = null;
        ShelfAction fallbackMenuCandidate = null;
        Rect ancRect = new Rect();

        for (AccessibilityNodeInfo h : headers) {
            h.getBoundsInScreen(hb);
            AccessibilityNodeInfo container = h.getParent();
            for (int depth = 0; depth < 6 && container != null; depth++, container = container.getParent()) {
                container.getBoundsInScreen(ancRect);
                if (ancRect.width() * 100L >= rb.width() * 80L) break;
            }
            if (container == null) continue;

            ShelfAction[] foundCand = new ShelfAction[2]; // [0]=directHide, [1]=fallbackMenu
            ShelfAction exact = scanShelfButtons(container, h, hb, rb, minTop, maxBottom, btnMinCenterX,
                    rowTol, maxBtnW, maxBtnH, foundCand);
            if (exact != null) {
                setStatus(outStatus, "⋮");
                return exact;
            }
            if (foundCand[0] == null && foundCand[1] == null
                    && ancRect.height() * 100L <= rb.height() * 85L && container.getParent() != null) {
                exact = scanShelfButtons(container.getParent(), h, hb, rb, minTop, maxBottom, btnMinCenterX,
                        rowTol, maxBtnW, maxBtnH, foundCand);
                if (exact != null) {
                    setStatus(outStatus, "⋮");
                    return exact;
                }
            }
            if (directHideCandidate == null && foundCand[0] != null) directHideCandidate = foundCand[0];
            if (fallbackMenuCandidate == null && foundCand[1] != null) fallbackMenuCandidate = foundCand[1];
        }

        if (directHideCandidate != null) {
            setStatus(outStatus, "direkt gizle");
            return directHideCandidate;
        }
        if (fallbackMenuCandidate != null) {
            setStatus(outStatus, "⋮ konum");
            return fallbackMenuCandidate;
        }
        setStatus(outStatus, sawHeader ? "başlık var, ⋮ yok" : "raf yok");
        return null;
    }

    private static void setStatus(String[] outStatus, String msg) {
        if (outStatus != null && outStatus.length > 0) outStatus[0] = msg;
    }

    private static boolean isShortsHeader(AccessibilityNodeInfo h, Rect rb, int minTop, int maxBottom,
                                          int headerMaxLeft, int headerMaxRight, Rect outHb) {
        if (h == null || !h.isVisibleToUser()) return false;
        if (!matchesLabel(h.getText(), "Shorts") && !matchesLabel(h.getContentDescription(), "Shorts")) return false;
        h.getBoundsInScreen(outHb);
        if (outHb.isEmpty()) return false;
        if (outHb.top < minTop || outHb.bottom > maxBottom) return false;
        if (outHb.left > headerMaxLeft || outHb.right > headerMaxRight) return false;
        if (isNodeSelected(h)) return false;
        return !inFilterChipBar(h, rb);
    }

    /** Excludes horizontal filter-chip rows (e.g. "Tümü / Shorts / Müzik"). */
    private static boolean inFilterChipBar(AccessibilityNodeInfo h, Rect rb) {
        boolean chipClickable = h.isClickable();
        if (!chipClickable) {
            AccessibilityNodeInfo dp = h.getParent();
            chipClickable = dp != null && dp.isClickable();
        }
        if (!chipClickable) return false;
        Rect ab = new Rect();
        AccessibilityNodeInfo p = h.getParent();
        for (int i = 0; i < 3 && p != null; i++, p = p.getParent()) {
            if (!p.isScrollable()) continue;
            p.getBoundsInScreen(ab);
            if (ab.width() * 100L > rb.width() * 70L && ab.height() * 100L < rb.height() * 10L) {
                return true;
            }
        }
        return false;
    }

    private static ShelfAction scanShelfButtons(AccessibilityNodeInfo container, AccessibilityNodeInfo header,
                                                Rect hb, Rect rb, int minTop, int maxBottom, int btnMinCenterX,
                                                int rowTol, int maxBtnW, int maxBtnH, ShelfAction[] outCandidates) {
        int tol = Math.max(rowTol, hb.height());
        int fallbackMinCenterX = rb.left + (int) (rb.width() * 0.82f);
        int fallbackMaxW = (int) (rb.width() * 0.16f);
        int fallbackMaxH = (int) (rb.height() * 0.08f);

        java.util.ArrayDeque<AccessibilityNodeInfo> q = new java.util.ArrayDeque<>();
        q.add(container);
        Rect nb = new Rect();
        int seen = 0;
        while (!q.isEmpty() && seen++ < 60) {
            AccessibilityNodeInfo n = q.poll();
            if (n == null) continue;
            if (n != header && n.isVisibleToUser()) {
                n.getBoundsInScreen(nb);
                if (!nb.isEmpty()
                        && nb.top >= minTop && nb.bottom <= maxBottom
                        && nb.centerX() >= btnMinCenterX
                        && nb.left >= hb.right
                        && Math.abs(nb.centerY() - hb.centerY()) <= tol
                        && nb.width() <= maxBtnW && nb.height() <= maxBtnH) {
                    AccessibilityNodeInfo target = clickableCompact(n, maxBtnW, maxBtnH, 2);
                    if (target != null) {
                        String desc = normTr(n.getContentDescription());
                        String txt = normTr(n.getText());
                        if (desc.isEmpty() && target != n) desc = normTr(target.getContentDescription());
                        if (containsAny(desc, YT_SHELF_MENU_DESC) || containsAny(txt, YT_SHELF_MENU_DESC)) {
                            return new ShelfAction(target, false);
                        }
                        if (outCandidates[0] == null
                                && (containsAny(desc, YT_SHELF_HIDE_DESC) || containsAny(txt, YT_SHELF_HIDE_DESC))) {
                            outCandidates[0] = new ShelfAction(target, true);
                        } else if (outCandidates[1] == null
                                && txt.isEmpty()
                                && nb.centerX() >= fallbackMinCenterX
                                && nb.width() <= fallbackMaxW && nb.height() <= fallbackMaxH) {
                            outCandidates[1] = new ShelfAction(target, false);
                        }
                    }
                }
            }
            int cnt = Math.min(n.getChildCount(), 16);
            for (int i = 0; i < cnt; i++) {
                AccessibilityNodeInfo c = n.getChild(i);
                if (c != null) q.add(c);
            }
        }
        return null;
    }

    private static boolean containsAny(String haystack, String[] needles) {
        if (haystack.isEmpty()) return false;
        for (String needle : needles) {
            if (haystack.contains(needle)) return true;
        }
        return false;
    }

    private static AccessibilityNodeInfo clickableCompact(AccessibilityNodeInfo n, int maxW, int maxH, int maxDepth) {
        Rect b = new Rect();
        AccessibilityNodeInfo cur = n;
        for (int i = 0; i <= maxDepth && cur != null; i++, cur = cur.getParent()) {
            if (!cur.isClickable()) continue;
            cur.getBoundsInScreen(b);
            if (!b.isEmpty() && b.width() <= maxW && b.height() <= maxH) return cur;
            return null;
        }
        return null;
    }

    /** Finds the clickable "Daha az Shorts göster" / "Show fewer Shorts" item across open YouTube windows. */
    static AccessibilityNodeInfo findFewerShortsItem(List<AccessibilityNodeInfo> roots) {
        if (roots == null) return null;
        for (AccessibilityNodeInfo root : roots) {
            if (root == null) continue;
            List<AccessibilityNodeInfo> found = root.findAccessibilityNodeInfosByText("Shorts");
            if (found != null) {
                for (AccessibilityNodeInfo n : found) {
                    if (n == null || !n.isVisibleToUser()) continue;
                    if (matchesFewerShorts(n.getText()) || matchesFewerShorts(n.getContentDescription())) {
                        AccessibilityNodeInfo click = clickableAncestor(n, 4);
                        if (click != null) return click;
                    }
                }
            }
            // Fallback bounded BFS for items like "30 gün boyunca gizle" or Litho nodes missed by text search.
            java.util.ArrayDeque<AccessibilityNodeInfo> q = new java.util.ArrayDeque<>();
            q.add(root);
            int seen = 0;
            while (!q.isEmpty() && seen++ < 150) {
                AccessibilityNodeInfo n = q.poll();
                if (n == null) continue;
                if (n.isVisibleToUser()
                        && (matchesFewerShorts(n.getText()) || matchesFewerShorts(n.getContentDescription()))) {
                    AccessibilityNodeInfo click = clickableAncestor(n, 4);
                    if (click != null) return click;
                }
                int cnt = Math.min(n.getChildCount(), 16);
                for (int i = 0; i < cnt; i++) {
                    AccessibilityNodeInfo c = n.getChild(i);
                    if (c != null) q.add(c);
                }
            }
        }
        return null;
    }

    private static boolean matchesFewerShorts(CharSequence cs) {
        String s = normTr(cs);
        if (s.isEmpty() || s.length() > 80) return false;
        if (s.contains("gösterilecek") || s.contains("gosterilecek")
                || s.contains("will show") || s.contains("we'll show")
                || s.contains("geri al") || s.contains("undo")) {
            return false;
        }
        if ((s.contains("shorts") || s.contains("short"))
                && (s.contains("daha az") || s.contains("gizle")
                || s.contains("gösterme") || s.contains("gosterme")
                || s.contains("fewer") || s.contains("less") || s.contains("hide"))) {
            return true;
        }
        return ((s.contains("30 gün") || s.contains("30 gun")) && s.contains("gizle"))
                || (s.contains("30 days") && s.contains("hide"));
    }

    private static AccessibilityNodeInfo clickableAncestor(AccessibilityNodeInfo n, int maxDepth) {
        AccessibilityNodeInfo cur = n;
        for (int i = 0; i <= maxDepth && cur != null; i++, cur = cur.getParent()) {
            if (cur.isClickable()) return cur;
        }
        return null;
    }
}
