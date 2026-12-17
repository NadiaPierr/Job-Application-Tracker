import java.awt.Color;
import javax.swing.UIManager;
import javax.swing.UnsupportedLookAndFeelException;
import javax.swing.plaf.ColorUIResource;
import javax.swing.plaf.metal.DefaultMetalTheme;
import javax.swing.plaf.metal.MetalLookAndFeel;
import javax.swing.plaf.metal.OceanTheme;

enum TrackerTheme {
    LIGHT(0xF2F5FA, 0xFFFFFF, 0x18263E, 0x4C5B73, 0xD5DDEA, 0x244CC4, 0xE7EEFF),
    DARK(0x131823, 0x1C2433, 0xEDF2FC, 0xADBBD1, 0x48566E, 0xA7BEFF, 0x2F4062);

    final ColorUIResource canvas;
    final ColorUIResource surface;
    final ColorUIResource ink;
    final ColorUIResource muted;
    final ColorUIResource border;
    final ColorUIResource accent;
    final ColorUIResource selected;
    final Color primaryButton;

    TrackerTheme(int canvas, int surface, int ink, int muted, int border, int accent, int selected) {
        this.canvas = new ColorUIResource(canvas);
        this.surface = new ColorUIResource(surface);
        this.ink = new ColorUIResource(ink);
        this.muted = new ColorUIResource(muted);
        this.border = new ColorUIResource(border);
        this.accent = new ColorUIResource(accent);
        this.selected = new ColorUIResource(selected);
        primaryButton = new Color(0x244CC4);
    }

    void install() {
        MetalLookAndFeel.setCurrentTheme(this == DARK ? new DarkMetalTheme() : new OceanTheme());
        try {
            UIManager.setLookAndFeel(new MetalLookAndFeel());
        } catch (UnsupportedLookAndFeelException exception) {
            throw new IllegalStateException("Swing could not load its built-in theme.", exception);
        }
    }

    private static final class DarkMetalTheme extends DefaultMetalTheme {
        @Override public String getName() { return "Tracker Dark"; }
        @Override protected ColorUIResource getPrimary1() { return DARK.accent; }
        @Override protected ColorUIResource getPrimary2() { return DARK.border; }
        @Override protected ColorUIResource getPrimary3() { return DARK.selected; }
        @Override protected ColorUIResource getSecondary1() { return DARK.border; }
        @Override protected ColorUIResource getSecondary2() { return DARK.muted; }
        @Override protected ColorUIResource getSecondary3() { return DARK.surface; }
        @Override protected ColorUIResource getBlack() { return DARK.ink; }
        @Override protected ColorUIResource getWhite() { return DARK.surface; }
        @Override public ColorUIResource getFocusColor() { return DARK.accent; }
    }
}
