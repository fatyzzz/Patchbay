package bml.panels;

import java.util.ArrayList;
import java.util.List;

import bitwig.obf.ajC; // a window's project view
import bitwig.obf.SR; // a tab group (several panels, one shown)
import bitwig.obf.TI; // a display profile: its windows and their layouts
import bitwig.obf.TU; // a panel
import bitwig.obf.TZ; // the Browser panel
import bitwig.obf.Uc; // a splitter between two parts of a window's layout
import bitwig.obf.Tr; // the mixer panel
import bitwig.obf.Tw; // a mode (ARRANGE, MIX, EDIT)
import bitwig.obf.Ty; // a main area: one layout per mode
import bitwig.obf.TD; // a part of a window's layout
import bitwig.obf.TG; // one mode's layout in a main area
import bitwig.obf.Ud; // a splitter between two parts of a layout

/**
 * Puts the registered views into a display profile when Bitwig builds it. Beside Bitwig's own
 * modes, each view becomes one more tab of every tab group inside a mode's layout (Bitwig's lower
 * panel of the mode: in Single Large Monitor the "complementary panel" with Detail Editor, Devices and
 * Mixer), after Bitwig's own tabs, in the views' order. A mode without such a tab group doesn't
 * get the views (logged once per profile).
 *
 * A view that replaces the mixer (View.replaces) is, in a mode whose main content is the mixer
 * (MIX), a choice with it instead (MainChoice: the mixer and the view take turns as the main
 * content), and not also a tab of that mode's lower panel.
 *
 * A view on the browser side (View.side) is instead one more tab of each window's browser side, or
 * a column beside it (View.sideColumn, side columns: Stack.besideEdge); where a layout mod made the
 * browser side's panels side columns, one more of those columns (placeSide).
 */
final class Placement {
    private Placement() {
    }

    /** The profile's views placement; returns how many tabs were added. */
    static int place(TI profile) {
        List<Registry.Declared> views = Registry.mainViews(); // views on a side: placeSide
        if (profile == null || views.isEmpty()) return 0;
        int added = 0;
        int modesWithout = 0;
        for (int w = 0; w < profile.EeZ(); w++) { // its windows
            for (Ty main : mainAreas(profile.EtF(w).pBI())) {
                for (int c = 0; c < main.sWl(); c++) { // its modes' layouts
                    TG mode = main.EtF(c);
                    MainChoice choice = mainChoice(mode, views);
                    if (choice != null) added += choice.KXC().size() - 1;
                    List<SR> groups = new ArrayList<>();
                    if (mode.pBI() != null) tabGroups(mode.pBI(), groups);
                    groups.remove(choice);
                    if (groups.isEmpty() && choice == null) modesWithout++;
                    for (SR group : groups) {
                        for (Registry.Declared view : views) {
                            if (choice != null && view.replaces != null) continue; // this mode has it as the main content's choice
                            try {
                                ViewNode node = new ViewNode();
                                node.init(view, false);
                                group.dHm(node); // one more tab, after the group's own (ajL.cfM(akQ), as Bitwig adds its tabs)
                                added++;
                            } catch (Throwable failure) {
                                Registry.LOG.log("view " + view.who() + " could not be placed in " + group.aCK(), failure);
                            }
                        }
                    }
                }
            }
        }
        if (added == 0) {
            Registry.LOG.log("display profile " + profile.ddv() + " has no tab group in a mode's layout; the views aren't shown in it");
        } else if (modesWithout > 0) {
            Registry.LOG.log("display profile " + profile.ddv() + ": " + modesWithout
                    + " mode layout(s) have no tab group; the views aren't shown there");
        }
        return added;
    }

    /**
     * In a mode whose main content is the mixer, and with views that replace the mixer: the
     * mixer's place becomes a choice between the mixer and those views (the mixer first and by
     * default). Null when the mode's main content isn't the mixer or no view replaces it.
     */
    private static MainChoice mainChoice(TG mode, List<Registry.Declared> views) {
        List<Registry.Declared> replacing = new ArrayList<>();
        for (Registry.Declared view : views) if ("mixer".equals(view.replaces)) replacing.add(view);
        if (replacing.isEmpty() || mode.pBI() == null) return null;
        TU mixer = mainPanel(mode.pBI(), Tr.class);
        if (mixer == null || !(mixer.c2s() instanceof Uc parent)) return null; // uva(): its parent part
        try {
            boolean first = parent.sWl() == mixer;
            MainChoice choice = MainChoice.create(mixer.aCK() + "_choice");
            if (first) parent.emA(Ty.dHm("panel-stand-in")); // takes the mixer out (parts are moved through a stand-in)
            else parent.KYe(Ty.dHm("panel-stand-in"));
            choice.dHm(mixer); // the mixer: the first choice
            for (Registry.Declared view : replacing) {
                ViewNode node = new ViewNode();
                node.init(view, false);
                choice.dHm(node);
            }
            choice.qXV(0); // the mixer by default
            if (first) parent.emA(choice);
            else parent.KYe(choice);
            return choice;
        } catch (Throwable failure) {
            Registry.LOG.log("could not make the mixer's place a choice in a mode's layout", failure);
            return null;
        }
    }

    /** A panel of that class in a mode's layout, outside its tab groups (its main content), or null. */
    private static TU mainPanel(TD node, Class<?> panelClass) {
        if (node instanceof SR || node instanceof Ty) return null; // a tab group's tabs aren't main content
        if (panelClass.isInstance(node)) return (TU) node;
        if (node instanceof Ud split) {
            TU found = split.sWl() != null ? mainPanel(split.sWl(), panelClass) : null;
            return found != null ? found : split.Ni2() != null ? mainPanel(split.Ni2(), panelClass) : null;
        }
        return null;
    }

    /**
     * The views on the browser side, in each window: one more tab of the browser side's tab group
     * (after Bitwig's own tabs, as in a lower panel), or with View.sideColumn a side column beside
     * the group, towards the main area. In a window whose browser side a layout mod made side
     * columns (the Browser panel is a column), every browser-side view is one more of those columns,
     * after theirs: a column view shown by default, a tab view hidden (as a tab not chosen). A
     * window with neither doesn't show them (logged once per profile).
     */
    static void placeSide(Layouts layout, TI profile) {
        List<Registry.Declared> views = Registry.sideViews("browser");
        if (profile == null || views.isEmpty()) return;
        int placed = 0, windowsWithout = 0;
        for (int w = 0; w < profile.EeZ(); w++) { // its windows
            TD root = profile.EtF(w).pBI();
            List<SR> groups = new ArrayList<>();
            browserSides(root, groups);
            if (groups.isEmpty()) {
                Stack columns = layout.browserColumns(root);
                if (columns == null) {
                    windowsWithout++;
                    continue;
                }
                for (Registry.Declared view : views) {
                    try {
                        ViewNode node = new ViewNode();
                        node.init(view, true, view.sideColumn);
                        columns.addColumns(List.of(new Stack.Entry(view, node, null)));
                        placed++;
                    } catch (Throwable failure) {
                        Registry.LOG.log("view " + view.who() + " could not be placed among the browser side's columns", failure);
                    }
                }
                continue;
            }
            for (SR group : groups) {
                for (Registry.Declared view : views) {
                    try {
                        if (view.sideColumn && placeColumn(layout, group, view)) {
                            placed++;
                            continue;
                        }
                        ViewNode node = new ViewNode();
                        node.init(view, false);
                        group.dHm(node); // one more tab, after the group's own (ajL.cfM(akQ), as Bitwig adds its tabs)
                        placed++;
                    } catch (Throwable failure) {
                        Registry.LOG.log("view " + view.who() + " could not be placed on the browser side " + group.aCK(), failure);
                    }
                }
            }
        }
        if (placed == 0) {
            Registry.LOG.log("display profile " + profile.ddv() + " has no browser side; its browser-side views aren't shown in it");
        } else if (windowsWithout > 0) {
            Registry.LOG.log("display profile " + profile.ddv() + ": " + windowsWithout
                    + " window(s) have no browser side; its browser-side views aren't shown there");
        }
    }

    /**
     * A column view beside a browser side's tab group: one more of the side columns beside the group
     * (made once per group, Stack.besideEdge). False, logged, when the group isn't in a left/right
     * splitter: the view is then a tab.
     */
    private static boolean placeColumn(Layouts layout, SR group, Registry.Declared view) {
        if (!(group.c2s() instanceof Uc outer) || !outer.KXC()) { // uva(): its parent part; lYc(): left/right
            Registry.LOG.log("view " + view.who() + ": the browser side " + group.aCK() + " isn't beside the main area; a tab instead of a column");
            return false;
        }
        Stack columns = layout.columnsBeside(outer, group);
        ViewNode node = new ViewNode();
        node.init(view, true, true); // its own "is shown", shown by default
        columns.addColumns(List.of(new Stack.Entry(view, node, null)));
        return true;
    }

    /**
     * The browser sides of a window's layout: tab groups outside its main areas that hold the
     * Browser panel (akW). Not inside a main area: those are the modes' own tab groups.
     */
    private static void browserSides(TD node, List<SR> found) {
        if (node == null || node instanceof Ty) return; // a main area: the modes' layouts
        if (node instanceof SR group) {
            for (Object tab : group.KXC()) { // its panels
                if (tab instanceof TZ) {
                    found.add(group);
                    return;
                }
            }
            return;
        }
        if (node instanceof Ud split) {
            browserSides(split.sWl(), found);
            browserSides(split.Ni2(), found);
        }
    }

    /** Whether the part holds the node (itself or below it, through splitters). */
    static boolean holds(TD part, Object node) {
        if (part == null) return false;
        if (part == node) return true;
        return part instanceof Ud split && (holds(split.sWl(), node) || holds(split.Ni2(), node));
    }

    /** The main areas (mode switches) of a window's layout. */
    private static List<Ty> mainAreas(TD root) {
        List<Ty> found = new ArrayList<>();
        collectMain(root, found);
        return found;
    }

    private static void collectMain(TD node, List<Ty> found) {
        if (node instanceof Ty main) {
            found.add(main);
            return;
        }
        if (node instanceof Ud split) {
            if (split.sWl() != null) collectMain(split.sWl(), found);
            if (split.Ni2() != null) collectMain(split.Ni2(), found);
        }
    }

    /** The tab groups in a mode's layout (not inside a nested main area). */
    private static void tabGroups(TD node, List<SR> found) {
        if (node instanceof SR group) {
            found.add(group);
            return;
        }
        if (node instanceof Ud split) {
            if (split.sWl() != null) tabGroups(split.sWl(), found);
            if (split.Ni2() != null) tabGroups(split.Ni2(), found);
        }
    }

    /** The node of a view in a window's current mode (on its browser side for a side view), or null if the view isn't there. */
    static ViewNode nodeIn(ajC window, Registry.Declared view) {
        TI profile = window.qzH();             // the window's display profile
        Tw mode = window.kxc().axb();          // the current mode (from the window's view settings)
        TD root = profile.EtF(window.gJc()).pBI(); // this window's layout
        if (view.side != null) { // a tab of the window's browser side
            List<SR> groups = new ArrayList<>();
            browserSides(root, groups);
            for (SR group : groups) {
                ViewNode node = find(group, view);
                if (node != null) return node;
            }
            return null;
        }
        for (Ty main : mainAreas(root)) {
            for (int c = 0; c < main.sWl(); c++) {
                TG layout = main.EtF(c);
                if (!layout.dHm(mode) || layout.pBI() == null) continue;
                ViewNode node = find(layout.pBI(), view);
                if (node != null) return node;
            }
        }
        return null;
    }

    private static ViewNode find(TD node, Registry.Declared view) {
        if (node instanceof SR group) {
            for (Object tab : group.KXC()) {
                if (tab instanceof ViewNode v && v.view() == view) return v;
            }
            return null;
        }
        if (node instanceof Ud split) {
            ViewNode first = split.sWl() != null ? find(split.sWl(), view) : null;
            return first != null ? first : split.Ni2() != null ? find(split.Ni2(), view) : null;
        }
        return null;
    }
}
