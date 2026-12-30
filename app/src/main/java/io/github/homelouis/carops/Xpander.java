package io.github.homelouis.carops;

/** Thai-market trims. Trims with the same rear bodywork share a model. */
enum Xpander {
    CROSS_2026("xpander-cross-2026", "Xpander Cross HEV", "2026", "cross-2026"),
    HEV_2026("xpander-hev-2026", "Xpander HEV", "2026", "hev-2026"),
    CROSS_PLAY("xpander-cross-play", "Xpander Cross HEV PLAY", "2025", "cross-play"),
    HEV_PLAY("xpander-hev-play", "Xpander HEV PLAY", "2025", "hev-play"),
    CROSS_2024("xpander-cross-hev", "Xpander Cross HEV", "2024–25", "cross-2024"),
    HEV_2024("xpander-hev", "Xpander HEV", "2024–25", "hev-2024"),
    CROSS_2023("xpander-cross-2023", "Xpander Cross", "2023", "cross-2023"),
    GT_2023("xpander-gt-2023", "Xpander GT", "2023", "facelift"),
    GT_2022("xpander-gt-2022", "Xpander GT", "2022", "facelift"),
    GLS_2022("xpander-gls-2022", "Xpander GLS-LTD", "2022", "facelift"),
    SPECIAL("xpander-special", "Xpander Special Edition", "2021", "special"),
    PASSION_RED("xpander-passion-red", "Xpander Passion Red", "2021", "passion-red"),
    CROSS_2020("xpander-cross-2020", "Xpander Cross", "2020–22", "cross-2020"),
    GT_2018("xpander-gt-2018", "Xpander GT", "2018–21", "original"),
    GLS_2018("xpander-gls-2018", "Xpander GLS-LTD", "2018–21", "original");

    static final String DEFAULT = CROSS_2026.id;
    private static final Xpander[] MODELS = values();

    final String id, label, year, art;

    Xpander(String id, String label, String year, String art) {
        this.id = id;
        this.label = label;
        this.year = year;
        this.art = "xpander_" + art;
    }

    String turnFile() { return art + "-turn.webp"; }
    String brakeFile() { return art + "-brake.webp"; }
    String meshFile() { return "models/" + art + ".mesh.gz"; }

    static Xpander find(String id) {
        for (Xpander model : MODELS) if (model.id.equals(id)) return model;
        return null;
    }
}
