import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.UIManager;
import javax.swing.UnsupportedLookAndFeelException;
import javax.swing.border.Border;
import javax.swing.plaf.BorderUIResource;
import javax.swing.plaf.ColorUIResource;
import javax.swing.plaf.FontUIResource;
import javax.swing.plaf.metal.DefaultMetalTheme;
import javax.swing.plaf.metal.MetalLookAndFeel;

enum TrackerTheme {
    LIGHT(0xF2F5FA, 0xFFFFFF, 0x18263E, 0x4C5B73, 0xD5DDEA, 0x244CC4, 0xE7EEFF, 0x8A3B00, 0xFFF1DF, 0xA8261C),
    DARK(0x131823, 0x1C2433, 0xEDF2FC, 0xADBBD1, 0x48566E, 0xA7BEFF, 0x2F4062, 0xFFC98A, 0x3D2E1D, 0xFFB4AB);

    final ColorUIResource canvas;
    final ColorUIResource surface;
    final ColorUIResource ink;
    final ColorUIResource muted;
    final ColorUIResource border;
    final ColorUIResource accent;
    final ColorUIResource selected;
    final ColorUIResource warning;
    final ColorUIResource warningSurface;
    final ColorUIResource error;
    final Color primaryButton;

    TrackerTheme(int canvas, int surface, int ink, int muted, int border, int accent, int selected,
                 int warning, int warningSurface, int error) {
        this.canvas = new ColorUIResource(canvas);
        this.surface = new ColorUIResource(surface);
        this.ink = new ColorUIResource(ink);
        this.muted = new ColorUIResource(muted);
        this.border = new ColorUIResource(border);
        this.accent = new ColorUIResource(accent);
        this.selected = new ColorUIResource(selected);
        this.warning = new ColorUIResource(warning);
        this.warningSurface = new ColorUIResource(warningSurface);
        this.error = new ColorUIResource(error);
        primaryButton = new Color(0x244CC4);
    }

    Color statusSurface(ApplicationStatus status) {
        return switch (status) {
            case SAVED, WITHDRAWN -> canvas;
            case APPLIED -> new Color(0xDCE6FF);
            case INTERVIEWING -> new Color(0xFFDFA8);
            case OFFERED -> new Color(0x17623F);
            case REJECTED -> new Color(0xF3DFE2);
        };
    }

    Color statusInk(ApplicationStatus status) {
        return switch (status) {
            case SAVED, WITHDRAWN -> muted;
            case APPLIED -> new Color(0x1B3C9E);
            case INTERVIEWING -> new Color(0x653600);
            case OFFERED -> Color.WHITE;
            case REJECTED -> new Color(0x7E2437);
        };
    }

    void install() {
        MetalLookAndFeel.setCurrentTheme(new FlatMetalTheme(this));
        try {
            UIManager.setLookAndFeel(new MetalLookAndFeel());
        } catch (UnsupportedLookAndFeelException exception) {
            throw new IllegalStateException("Swing could not load its built-in theme.", exception);
        }
        styleComponents();
    }

    /** Replaces the Metal appearance of standard components, including those inside the file chooser. */
    private void styleComponents() {
        FontUIResource body = new FontUIResource(TrackerUi.BODY);
        for (String component : new String[] {"Button", "CheckBoxMenuItem", "ComboBox", "Label", "List", "MenuItem",
                "RadioButtonMenuItem", "Table", "TableHeader", "TextArea", "TextField", "ToggleButton", "ToolTip"}) {
            UIManager.put(component + ".font", body);
        }
        for (String component : new String[] {"Button", "CheckBoxMenuItem", "ComboBox", "FileChooser", "List",
                "MenuItem", "Panel", "PopupMenu", "RadioButtonMenuItem", "ScrollBar", "ScrollPane", "Table",
                "TextArea", "TextField", "ToggleButton", "ToolTip", "Viewport"}) {
            UIManager.put(component + ".background", surface);
            UIManager.put(component + ".foreground", ink);
        }
        for (String component : new String[] {"CheckBoxMenuItem", "ComboBox", "List", "MenuItem",
                "RadioButtonMenuItem", "Table", "TextArea", "TextField"}) {
            UIManager.put(component + ".selectionBackground", selected);
            UIManager.put(component + ".selectionForeground", ink);
        }

        UIManager.put("ScrollBarUI", FlatScrollBarUI.class.getName());
        UIManager.put("ScrollBar.width", 12);
        UIManager.put("Tracker.scrollThumb", new ColorUIResource(this == DARK ? 0x71809B : 0x8492A9));
        UIManager.put("Tracker.scrollThumbActive", muted);
        UIManager.put("ScrollPane.border", border(BorderFactory.createLineBorder(border)));

        UIManager.put("PopupMenu.border", border(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(border), BorderFactory.createEmptyBorder(4, 4, 4, 4))));
        for (String item : new String[] {"MenuItem", "CheckBoxMenuItem", "RadioButtonMenuItem"}) {
            UIManager.put(item + ".border", border(BorderFactory.createEmptyBorder(7, 8, 7, 16)));
            UIManager.put(item + ".borderPainted", false);
            UIManager.put(item + ".disabledForeground", muted);
        }
        UIManager.put("CheckBoxMenuItem.checkIcon", new CheckIcon());
        UIManager.put("RadioButtonMenuItem.checkIcon", new CheckIcon());
        UIManager.put("Separator.foreground", border);
        UIManager.put("Separator.background", surface);

        UIManager.put("ComboBoxUI", FlatComboBoxUI.class.getName());
        UIManager.put("ComboBox.border", border(BorderFactory.createLineBorder(muted, 1, true)));
        UIManager.put("ComboBox.disabledBackground", canvas);
        UIManager.put("ComboBox.disabledForeground", muted);

        Border field = BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(muted, 1, true),
                BorderFactory.createEmptyBorder(5, 7, 5, 7));
        UIManager.put("TextField.border", border(field));
        Border button = border(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(border, 1, true),
                BorderFactory.createEmptyBorder(6, 12, 6, 12)));
        UIManager.put("Button.border", button);
        UIManager.put("Button.select", selected);
        UIManager.put("ToggleButton.select", selected);

        UIManager.put("SplitPaneUI", "javax.swing.plaf.basic.BasicSplitPaneUI");
        UIManager.put("SplitPane.background", canvas);
        UIManager.put("SplitPaneDivider.border", border(BorderFactory.createEmptyBorder()));

        UIManager.put("ProgressBarUI", "javax.swing.plaf.basic.BasicProgressBarUI");
        UIManager.put("ProgressBar.background", canvas);
        UIManager.put("ProgressBar.foreground", accent);
        UIManager.put("ProgressBar.border", border(BorderFactory.createEmptyBorder()));

        UIManager.put("ToolTip.border", border(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(border), BorderFactory.createEmptyBorder(4, 7, 4, 7))));
        UIManager.put("Table.gridColor", border);
        UIManager.put("TableHeader.background", canvas);
        UIManager.put("TableHeader.foreground", muted);
        UIManager.put("TableHeader.cellBorder", border(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, border), BorderFactory.createEmptyBorder(7, 8, 7, 8))));
    }

    /** Marks a border as part of the theme so that a theme change replaces it. */
    private static Border border(Border border) {
        return new BorderUIResource(border);
    }

    /** A tick for selected menu items. */
    private static final class CheckIcon implements Icon {
        @Override public int getIconWidth() { return TrackerIcon.CHECK.getIconWidth(); }
        @Override public int getIconHeight() { return TrackerIcon.CHECK.getIconHeight(); }

        @Override
        public void paintIcon(Component component, Graphics graphics, int x, int y) {
            if (component instanceof AbstractButton item && item.isSelected()) {
                TrackerIcon.CHECK.paintIcon(component, graphics, x, y);
            }
        }
    }

    /** Metal without the gradients of its default theme. */
    private static final class FlatMetalTheme extends DefaultMetalTheme {
        private final TrackerTheme colors;

        FlatMetalTheme(TrackerTheme colors) {
            this.colors = colors;
        }

        @Override public String getName() { return "Tracker"; }
        @Override protected ColorUIResource getPrimary1() { return colors.accent; }
        @Override protected ColorUIResource getPrimary2() { return colors.border; }
        @Override protected ColorUIResource getPrimary3() { return colors.selected; }
        @Override protected ColorUIResource getSecondary1() { return colors.border; }
        @Override protected ColorUIResource getSecondary2() { return colors.muted; }
        @Override protected ColorUIResource getSecondary3() { return colors.surface; }
        @Override protected ColorUIResource getBlack() { return colors.ink; }
        @Override protected ColorUIResource getWhite() { return colors.surface; }
        @Override public ColorUIResource getFocusColor() { return colors.accent; }
    }
}
