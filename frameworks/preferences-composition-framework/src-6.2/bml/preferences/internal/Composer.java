package bml.preferences.internal;

import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import bitwig.obf.aiS; // Bitwig's Settings styles, with the divider between sections
import bitwig.obf.cej; // the Settings window's sidebar
import bitwig.obf.cek; // the enum of Bitwig's own Settings pages
import bitwig.obf.ceJ; // the Settings page base
import bitwig.obf.dnJ; // a row or column of widgets
import bitwig.obf.cOY; // a widget
import bitwig.obf.YL3; // the sidebar entry's optional extra (null, as 6.1's 2-arg overload passed)
import bml.preferences.Page;
import bml.preferences.Section;
import bml.preferences.internal.Controls.Control;

/** Puts the mods' controls into Bitwig's Settings as it builds them. Every step contains its own failures. */
final class Composer {
    private Composer() {
    }

    /**
     * A Bitwig section's body with the mods' controls below Bitwig's own, or the body unchanged
     * when the section has none (or anything fails).
     */
    static cOY existing(Section section, cOY body) {
        if (section == null || body == null) return body;
        try {
            Registry.load();
            List<Control> controls = Registry.controls(section);
            if (controls.isEmpty()) return body;
            dnJ column = dnJ.axb(3); // a new column
            column.l1T(body); // Bitwig's own controls, as they are
            if (add(column, controls) == 0) return body;
            return column;
        } catch (Throwable t) {
            Registry.LOG.log("section " + section + " left unchanged", t);
            return body;
        }
    }

    /** Adds the mods' new sections for a page to the bottom of its column, each after a divider. */
    static void appendSections(dnJ column, Page page) {
        try {
            Registry.load();
            for (Registry.Declared s : Registry.sections(page)) {
                cOY widget = sectionWidget(s);
                if (widget == null) continue;
                column.l1T(aiS.ddv()); // the divider Bitwig puts between its sections
                column.l1T(widget);
            }
        } catch (Throwable t) {
            Registry.LOG.log("new sections on page " + page + " skipped", t);
        }
    }

    /** The label of the mod page being added to the sidebar right now (on Bitwig's UI thread), or null. */
    private static String addingPage;

    /** The literal label for the sidebar row Bitwig is creating, when it is a mod page's row; else null. */
    static String addingPage() {
        return addingPage;
    }

    /** Bitwig pages added so far, per sidebar being built. */
    private static final Map<cej, Integer> bitwigPages = new WeakHashMap<>();

    /** Adds the mods' pages to the Settings sidebar, below Bitwig's. */
    static void appendPages(cej sidebar) {
        // 6.2 adds its pages in a loop over cek.values() through one call, so the hook runs once per page: add ours after the last
        int n = bitwigPages.merge(sidebar, 1, Integer::sum);
        if (n < cek.values().length) return;
        bitwigPages.remove(sidebar);
        try {
            Registry.load();
            for (Registry.Declared p : Registry.pages()) {
                try {
                    dnJ column = dnJ.axb(3);
                    int added = 0;
                    for (Registry.Declared s : Registry.sections(Page.of(p.id()))) {
                        cOY widget = sectionWidget(s);
                        if (widget == null) continue;
                        if (added++ > 0) column.l1T(aiS.ddv());
                        column.l1T(widget);
                    }
                    if (added > 0) {
                        addingPage = p.label(); // its sidebar row gets this label (FrameworkHooks.sidebarRow)
                        try {
                            sidebar.dHm(p.label(), column, (YL3) null); // add the page (6.2 dropped the 2-arg overload that passed null)
                        } finally {
                            addingPage = null;
                        }
                    }
                } catch (Throwable t) {
                    Registry.LOG.log("page " + p.id() + " skipped", t);
                }
            }
        } catch (Throwable t) {
            Registry.LOG.log("mod pages skipped", t);
        }
    }

    /** A new section: Bitwig's section heading (with the mod's literal title) over its controls. */
    private static cOY sectionWidget(Registry.Declared section) {
        dnJ contents = dnJ.axb(3);
        if (add(contents, Registry.controls(Section.of(section.id()))) == 0) return null;
        return ceJ.dHm(ceJ.emA(section.label()), contents); // literal heading, then the section body
    }

    /**
     * Adds each control's widget; a control whose widget fails is logged and left out. The labelled
     * rows share one label column, so their value controls start at one x ({@link LabelColumn}).
     */
    private static int add(dnJ column, List<Control> controls) {
        int added = 0;
        LabelColumn labels = new LabelColumn();
        for (Control c : controls) {
            try {
                cOY widget = c.widget();
                try {
                    labels.join(widget);
                } catch (Throwable t) {
                    Registry.LOG.log("control " + c.who() + " keeps Bitwig's label width", t);
                }
                column.l1T(widget);
                added++;
            } catch (Throwable t) {
                Registry.LOG.log("control " + c.who() + " left out", t);
            }
        }
        return added;
    }
}
