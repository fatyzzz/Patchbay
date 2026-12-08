package bml.panels;

import bitwig.obf.ajC; // a window's project view
import bitwig.obf.Uc; // a splitter between two parts of a window's layout
import bitwig.obf.dni; // which side of a splitter keeps its size
import bitwig.obf.dnJ; // a row of widgets (here: a group of the bottom bar)
import bitwig.obf.Ty; // a main area (here only a stand-in)
import bitwig.obf.TD; // a part of a window's layout

/**
 * A left/right split of side columns: one column (a panel, keeping its own width) beside the rest
 * of the window towards the main area. The outermost column is Bitwig's own splitter; these are
 * nested inside it, one per further column. A layout part's saved values are keyed by its path of
 * names: every part of a column split is named flat under the outermost splitter, so the main
 * area keeps the path it has without the columns (nothing of it resets), and each column split is
 * named by its column ({@code <outer>.column_<panel>}), so its saved width stays with its panel.
 * A column kept as a share of the split (View.sideColumnShare) uses Bitwig's proportion modes and
 * is named {@code <outer>.share_<panel>}, so a saved share and a saved width in pixels never mix.
 * A hidden column leaves no strip (view-splitter), in these and in Bitwig's outer splitter.
 */
final class ColumnSplit extends Uc {
    private final Uc outer;  // Bitwig's splitter holding the outermost column
    private final TD column; // its panel
    final boolean share;      // its column keeps a share of the split (a proportion), not a width in pixels

    private ColumnSplit(Uc outer, TD column, boolean share) {
        this.outer = outer;
        this.column = column;
        this.share = share;
    }

    /**
     * The split for one column, with stand-ins as its parts until they are set; {@code share}:
     * the column keeps a share of the split rather than a width in pixels.
     */
    static ColumnSplit create(Uc outer, TD column, boolean share) {
        ColumnSplit split = new ColumnSplit(outer, column, share);
        split.emA(split.name(), true, Ty.dHm("panel-stand-in"), Ty.dHm("panel-stand-in")); // name, left/right, two stand-ins
        split.N_(); // Bitwig's initialisation
        return split;
    }

    /** Its name: by its column, and by what its saved value is (a width or a share). */
    private String name() {
        return (share ? "share_" : "column_") + column.aCK();
    }

    /**
     * Bitwig's splitter mode for its column on the given side: the column's side keeps its width
     * (SPLITTER_SETS_FIRST/SECOND_SIZE) or its share of the split (SPLITTER_SETS_FIRST/SECOND_PROPORTION,
     * whose value is the share of that side).
     */
    dni mode(boolean columnFirst) {
        if (share) return columnFirst ? dni.Yri : dni.Ori;
        return columnFirst ? dni.dHm : dni.emA;
    }

    /** Its column's panel. */
    TD column() {
        return column;
    }

    /** Its other part: the rest of the window towards the main area. */
    TD core() {
        return sWl() == column ? Ni2() : sWl();
    }

    /**
     * Puts its column on the given side (towards the window's edge) and the rest on the other,
     * with the column's side keeping its width or share: after a layout mod moved the edge to the other side
     * of the window (Panel: Choose Sides swaps the splitters it knows), every column follows. The
     * paths don't change (flat under the outer splitter), so widths and visibility stay. Nothing if
     * it is already so.
     */
    void settle(boolean columnFirst) {
        TD first = sWl(), second = Ni2();
        if ((first == column) == columnFirst) return;
        KYe(Ty.dHm("panel-stand-in")); // the second part: a stand-in (a part has one parent)
        emA(second);                     // the first part
        KYe(first);                      // the second part
        dHm(mode(columnFirst)); // the column's side keeps its width or share
    }

    /**
     * The bottom bar's left group: Bitwig adds the buttons of the panels outside the main area by
     * walking the layout, first part then second, so the columns are put beside their edge first
     * (settle) and the buttons follow the columns' order on screen.
     */
    @Override
    public void dHm(dnJ row, ajC window) {
        Layouts.settleAt(this);
        super.dHm(row, window);
    }

    /** The bottom bar's right group: as the left (cfM(dWb, aBW)). */
    @Override
    public void emA(dnJ row, ajC window) {
        Layouts.settleAt(this);
        super.emA(row, window);
    }

    /** Its path (also the key of its saved divider position: the column's width). */
    @Override
    public String VDc() {
        return outer.VDc() + "." + name();
    }

    /** Bitwig's path rule for its two parts: flat under the outermost splitter. */
    @Override
    public String dHm(TD child) {
        return outer.VDc() + "." + child.aCK(); // tSS(): the part's name
    }
}
