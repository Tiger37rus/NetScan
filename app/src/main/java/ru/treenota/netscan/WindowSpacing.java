package ru.treenota.netscan;

/** Insets belong to the measured window, which can rotate after the configuration callback. */
final class WindowSpacing {
    static int[] resolve(int width,int height,boolean phone,int left,int top,int right,int bottom,
                         int safeLeft,int safeTop,int safeRight,int safeBottom){
        boolean portrait=phone && width>0 && height>width;
        // A portrait handset can receive the previous landscape navigation bar inset.
        // Keep physical cutouts even when discarding a stale lateral navigation bar.
        return new int[]{Math.max(safeLeft,portrait?0:left),Math.max(top,safeTop),
            Math.max(safeRight,portrait?0:right),Math.max(bottom,safeBottom)};
    }
}
