package bml.panels;

import bitwig.obf.ajC; // a window's project view
import bitwig.obf.aBu; // a panel's widget
import bitwig.obf.czH; // Bitwig's generic description of a widget (6.2: one class, a value per type)
import bitwig.obf.aBv; // a main panel widget base, which holds the widget description
import bitwig.obf.cOY; // a widget
import com.bitwig.base.geom.tUt; // a widget size (width, height)

/**
 * A view's panel widget: Bitwig's panel widget (its layout node and panel style) with the view's
 * content, in Bitwig's scaled container, as its content widget (aYH.Hnt, "setContentWidget").
 */
final class ViewWidget extends aBu {
    private ViewWidget() {
    }

    static ViewWidget create(ViewNode node, ajC window, cOY content) {
        ViewWidget widget = new ViewWidget();
        widget.dHm(node, true); // its layout node and Bitwig's panel style
        widget.N_();            // Bitwig's initialisation
        widget.Yri(Scale.wrap(content, node.view())); // the content, at the view's scale
        return widget;
    }

    // ---------- Sizes: no minimum, no maximum (fills its place like a stock panel) ----------

    @Override
    public tUt lY_() {
        return tUt.dHm(); // zero
    }

    @Override
    public tUt lZ_() {
        return tUt.emA(); // unbounded
    }

    @Override
    public aBu dqG() {
        return this; // Bitwig's typed self
    }

    @Override
    public czH YFP() {
        return aBv.frH; // Bitwig's generic main panel widget description
    }
}
