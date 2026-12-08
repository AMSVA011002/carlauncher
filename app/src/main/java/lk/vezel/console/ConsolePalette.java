package lk.vezel.console;

/** The factory lighting choice changes UI colors, not the head unit's backlight. */
final class ConsolePalette {
    static final ConsolePalette DAY = new ConsolePalette(
            0xffeee5da, 0xfff9f5ef, 0xfff1e9df, 0xffd7c8ba, 0xff332831, 0xff6d5b5f,
            0xff8c5236, 0xffeddfd1, 0xffc9ab97, 0xff663624,
            0xff285b48, 0xffe3eee6, 0xffa9c6b3,
            0xff893829, 0xfff7e3d8, 0xffce9688);
    static final ConsolePalette NIGHT = new ConsolePalette(
            0xff101017, 0xff1a1922, 0xff15141d, 0xff3d343f, 0xfff4eae7, 0xffb7a7ae,
            0xffeab18b, 0xff3f2b2b, 0xff775144, 0xfff5c8aa,
            0xffabd6be, 0xff1c2c26, 0xff456256,
            0xffffc08b, 0xff452623, 0xff9b5d47);

    // Day's Home backdrop is blue frosted glass. Other screens still use DAY above.
    static final int HOME_DAY_TINT = 0xffceddf2, HOME_DAY_MAP = 0xb0ceddf2, HOME_DAY_TAG = 0xd9ceddf2;
    static final int HOME_DAY_SHEEN = 0x70ffffff, HOME_DAY_EDGE = 0x78516e95;
    static final int HOME_DAY_MAP_INK = 0xff534f51, HOME_DAY_TAG_INK = 0xff3c4e66;

    // Home cards: let at least a third of the Day backdrop and 42% of Night through.
    static final int GLASS_DAY_TOP = 0xa0080a10, GLASS_DAY_BOTTOM = 0xaa12141b, GLASS_DAY_RIM = 0x66f0f2f9;
    static final int GLASS_NIGHT_TOP = 0x8fceddf2, GLASS_NIGHT_BOTTOM = 0x93ceddf2, GLASS_NIGHT_RIM = 0x66ceddf2;
    private static final ConsolePalette GLASS_DAY = new ConsolePalette(
            DAY.base, 0x2813161c, 0x3811141a, 0x3beef1ff, 0xfffff7f0, 0xfff2e9e5,
            0xffffe3c8, 0x30583126, 0x76ffc89f, 0xffffe0c7,
            0xffb9edcf, 0xbc173b34, 0x7094d3b9,
            0xffffd2b4, 0xff4e2724, 0xffd77964);
    private static final ConsolePalette GLASS_NIGHT = new ConsolePalette(
            NIGHT.base, 0x28ceddf2, 0x38ceddf2, 0x6718263b, 0xff080f1b, 0xff101726,
            0xff06172f, 0x50e3ecfc, 0x7a152b46, 0xff0a1c36,
            0xff123427, 0xb0cbe7dc, 0x7a234c3c,
            0xff581b23, 0xfff2d6d5, 0xff9b514f);

    final int base, panel, inset, edge, ink, muted, accent, selected, selectedEdge, selectedInk;
    final int good, goodBg, goodEdge, warning, warningBg, warningEdge;

    static ConsolePalette forNight(boolean night) { return night ? NIGHT : DAY; }
    static ConsolePalette glassForNight(boolean night) { return night ? GLASS_NIGHT : GLASS_DAY; }

    private ConsolePalette(int base, int panel, int inset, int edge, int ink, int muted,
                           int accent, int selected, int selectedEdge, int selectedInk,
                           int good, int goodBg, int goodEdge, int warning, int warningBg, int warningEdge) {
        this.base = base;
        this.panel = panel;
        this.inset = inset;
        this.edge = edge;
        this.ink = ink;
        this.muted = muted;
        this.accent = accent;
        this.selected = selected;
        this.selectedEdge = selectedEdge;
        this.selectedInk = selectedInk;
        this.good = good;
        this.goodBg = goodBg;
        this.goodEdge = goodEdge;
        this.warning = warning;
        this.warningBg = warningBg;
        this.warningEdge = warningEdge;
    }
}
