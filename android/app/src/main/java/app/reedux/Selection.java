package app.reedux;

final class Selection {
    static final int ALL = 0;
    static final int CATEGORY = 1;
    static final int FEED = 2;
    static final Selection EVERYTHING = new Selection(ALL, 0);

    final int type;
    final long id;

    Selection(int type, long id) {
        this.type = type;
        this.id = id;
    }

    boolean same(Selection o) {
        return o != null && o.type == type && o.id == id;
    }

    String key() {
        return type + ":" + id;
    }
}
