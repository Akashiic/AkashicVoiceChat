package dev.akashic.voicechat.client.gui;

/** Shared hit and paint geometry in scaled GUI units, down to vanilla's 320 x 240. */
final class JadeLayout {

    static final int ROWS = 3;
    final int left, top, right, bottom;
    final int sidebar, voices, end, panelTop, panelBottom, rowHeight, masterY, track, trackEnd;

    JadeLayout(int width, int height) {
        int w = Math.min(436, width - 12);
        int h = Math.min(300, height - 12);
        left = (width - w) / 2;
        top = (height - h) / 2;
        right = left + w;
        bottom = top + h;
        sidebar = left + 9;
        voices = sidebar + w * 31 / 100 + 6;
        end = right - 9;
        panelTop = top + 32;
        panelBottom = bottom - 62;
        rowHeight = (panelBottom - panelTop - 24) / (ROWS + 1);
        masterY = rowY(ROWS);
        trackEnd = end - 54;
        track = voices + (trackEnd - voices) * 55 / 100;
    }

    int rowY(int index) {
        return panelTop + 24 + index * rowHeight + rowHeight / 2;
    }

    int hitSlider(int x, int y) {
        if (x < track || x > trackEnd) return -1;
        for (int i = 0; i <= ROWS; i++) {
            if (Math.abs(y - rowY(i)) <= 8) return i;
        }
        return -1;
    }

    int percent(int mouseX, int max) {
        // Keep unity gain reachable even when 300% spans fewer than 100 GUI units.
        if (mouseX == thumb(100, max)) return 100;
        int offset = Math.max(0, Math.min(trackEnd - track, mouseX - track));
        return Math.round((float) offset * max / (trackEnd - track));
    }

    int thumb(int percent, int max) {
        return track + Math.round((float) (trackEnd - track) * percent / max);
    }
}
