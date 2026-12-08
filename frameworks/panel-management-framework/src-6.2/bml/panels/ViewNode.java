package bml.panels;

import bitwig.obf.YL3; // a saved on/off value (a panel's "is shown")
import bitwig.obf.Mlr; // a saved text value (a tab group's choice)
import bitwig.obf.OvV; // the bottom bar's button padding
import bitwig.obf.ajC; // a window's project view
import bitwig.obf.aBu; // a panel's widget
import bitwig.obf.SR; // a tab group (several panels, one shown)
import bitwig.obf.TU; // a panel
import bitwig.obf.czH; // Bitwig's generic description of a widget (6.2: one class, a value per type)
import bitwig.obf.TW; // a panel base, which holds the panel description
import bitwig.obf.Tm; // a panel or tab group: which group of the bottom bar its buttons go to
import bitwig.obf.TD; // a part of a window's layout
import bitwig.obf.cTE; // a toggle button widget
import bitwig.obf.dmI; // the saved values a part of a layout declares
import bitwig.obf.dmO; // a saved text value
import bitwig.obf.cHL; // a clickable action that runs a Runnable
import bitwig.obf.cOY; // a widget
import bitwig.obf.cQf; // an action, as a button takes it
import bitwig.obf.dAO; // a widget style from the theme
import bitwig.obf.O2w; // the bottom bar's button colour

/**
 * A view's panel node, the framework's own: one per place the view is in. The framework names it,
 * gives it its icon, title and button, declares the view's saved values and puts it in the layout;
 * the mod supplies the content (View.content). Not part of the API: a mod's code compiles against
 * Bitwig's names through the mod kit, so the API passes Bitwig objects only as Object.
 *
 * Beside Bitwig's own modes (ARRANGE / MIX / EDIT) a view is one more tab of each mode's lower tab
 * group: its button sits in the bottom bar's row for that mode, next to Bitwig's tabs, and a click
 * shows it in the lower panel (or closes the panel if it is already shown), as Bitwig's own tabs
 * do. Each mode has its own node, so each mode remembers its own lower panel.
 */
final class ViewNode extends TU {
    private Registry.Declared view;

    ViewNode() {
    }

    /** The view's content for one window, from the mod (View.content). */
    private cOY content(ajC window) {
        ViewNode node = this;
        return (cOY) view.content.apply(new ViewContext() {
            @Override
            public Object window() {
                return window;
            }

            @Override
            public boolean shown() {
                YL3 shown = node.dHm(window.kxc()); // its "is shown" in a stack; none as a tab
                return shown == null || shown.getBoolValue();
            }

            @Override
            public String savedKey(String key) {
                return view.savedKey(key);
            }
        });
    }

    /**
     * The view's saved values, declared as Bitwig's panels declare theirs (the mixer its fader
     * height): one per profile under the view's own key, declared by the first of its nodes
     * (Bitwig's saved values allow each name once).
     */
    @Override
    public void dHm(dmI values) {
        for (var text : view.savedTexts.entrySet()) {
            String key = view.savedKey(text.getKey());
            if (values.dHm(key) == null) values.dHm(dmO.dHm(key, text.getValue()));
        }
    }

    /**
     * Called by the framework once, before the node is placed: as a tab of a tab group (shown by
     * the group's choice) or as a view of a stack (its own "is shown", hidden by default).
     */
    final void init(Registry.Declared view, boolean inStack) {
        init(view, inStack, false);
    }

    /**
     * As {@link #init(Registry.Declared, boolean)}; {@code shown}: in a stack or side columns,
     * whether it is shown by default (a side column view: View.sideColumn).
     */
    final void init(Registry.Declared view, boolean inStack, boolean shown) {
        this.view = view;
        KYe(view.nodeName()); // its name: the path segment of its saved values
        EeZ = view.icon;      // its icon
        Pwh = view.label;     // its button's text
        lxS(inStack);         // in a stack: an "is shown" of its own; a tab: none
        if (inStack) kxY(shown); // hidden by default, unless shown
        N_();                 // Bitwig's initialisation
    }

    /**
     * Which group of the bottom bar its button goes to (Bitwig reads it as it adds the buttons of
     * the panels outside the main area: true the left group, false the right). In side columns:
     * the group of the columns' edge (the browser side's), on whichever side of the window it is
     * now, so the button stays with the browser side's buttons. Elsewhere Bitwig's own flag.
     */
    @Override
    public boolean fWc() {
        try {
            Stack stack = Layouts.stackOf(this);
            if (stack != null && stack.side) {
                TD edge = stack.edgePart();
                return edge instanceof Tm grouped ? grouped.fWc() : stack.edgeOnLeft();
            }
        } catch (Throwable failure) {
            Registry.LOG.log("could not find the side of " + view.who() + "'s button", failure);
        }
        return super.fWc();
    }

    /**
     * Whether Bitwig puts a divider before its button (akQ.Hnt reads it; Bitwig adds one only after
     * another button). In side columns: only the first of the mods' columns' buttons in the bar, so
     * the mods' buttons sit together, set apart from the browser side's by one divider as the
     * keyboard's is, the same with the browser side on the left or the right. Elsewhere Bitwig's
     * own flag.
     */
    @Override
    public boolean NZt() {
        try {
            Stack stack = Layouts.stackOf(this);
            if (stack != null && stack.side) return stack.firstModButton() == this;
        } catch (Throwable failure) {
            Registry.LOG.log("could not find the divider of " + view.who() + "'s button", failure);
        }
        return super.NZt();
    }

    Registry.Declared view() {
        return view;
    }

    /** Its title (Bitwig's "Show ... Panel" menu item). */
    @Override
    public String qXV() {
        return view.label;
    }

    /** Its widget, built once per window: Bitwig's panel widget, holding the content at the view's scale. */
    @Override
    public aBu emA(ajC window) {
        return ViewWidget.create(this, window, content(window));
    }

    /** Bitwig's typed self. */
    @Override
    public TU sWl() {
        return this;
    }

    /** Its meta: Bitwig's generic panel description, TW.l1T in 6.2 (the abstract base throws). */
    @Override
    public czH qyC() {
        return TW.l1T;
    }

    /**
     * Its button, as Bitwig builds a panel's button (akQ.FzB): the same calls in the same order,
     * with the framework's click action in place of Bitwig's, which Bitwig looks up by panel class
     * and has none for a mod's panel. A tab group then binds its lit state to its choice.
     */
    @Override
    public cTE Ori(ajC window) {
        cTE button = cTE.vdB();                                   // a toggle button
        button.dHm((cQf) cHL.dHm(new ViewAction(view.key() + "_click", "Show " + view.label),
                (Runnable) () -> toggle(window)));               // the click
        button.zT(dqG());                                       // the icon
        button.Rys(Pwh);                                         // the text field Bitwig sets
        button.emA(O2w.dHm());                                    // the colour
        button.a_(OvV.dHm());                                    // the padding
        button.Rys("Show " + qXV() + " Panel");                  // the tooltip
        button.v2m(true);
        button.dHm((dAO) button.jF_().Shi().dHm("Borderless")); // Bitwig's borderless style, through the style setter dAE.cfM(elA)
        Scale.addMenu(button, view);                             // right-click: its scale
        return button;
    }

    /**
     * Shows this node's tab in its tab group, or closes the group if it is already shown: what
     * Bitwig's panel toggle (aBW.cfM(Class, boolean)) does for a tab, for this node.
     */
    void toggle(ajC window) {
        try {
            SR group = (SR) KYe(SR.class); // the tab group holding it
            if (group == null) return;
            Mlr choice = group.dHm(window.kxc()); // its saved choice in this window's view settings
            if (choice == null) return;
            String name = aCK();
            if (group.bau() && name.equals(choice.getValue())) choice.setValue(""); // shown: close the group
            else choice.setValue(name);                                             // show it
        } catch (Throwable failure) {
            Registry.LOG.log("could not show " + view.who(), failure);
        }
    }
}
