package mclauncher.ui;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLaf;

import javax.swing.UIManager;
import java.awt.Color;
import java.util.Map;

/** Aspecto general del launcher: negro, texto claro y acentos blancos. */
public final class Look {
    private Look() {}

    public static void install() {
        Logo.applyToAllWindows();
        FlatLaf.setGlobalExtraDefaults(Map.of(
                "@background", "#0A0A0C",
                "@foreground", "#E8E8EC",
                "@accentColor", "#E6E6EA",
                "@selectionBackground", "#2E2E36",
                "@selectionForeground", "#FFFFFF"));
        FlatDarkLaf.setup();
        UIManager.put("Component.arc", 10);
        UIManager.put("Button.arc", 10);
        UIManager.put("TextComponent.arc", 8);
        UIManager.put("ScrollBar.showButtons", false);
        UIManager.put("ScrollBar.thumbArc", 999);
        UIManager.put("ScrollBar.thumbInsets", new java.awt.Insets(2, 2, 2, 2));
        UIManager.put("ScrollBar.track", new Color(0, 0, 0, 0));
        UIManager.put("ScrollBar.thumb", new Color(0x2C2C33));
        UIManager.put("ScrollBar.hoverThumbColor", new Color(0x45454E));
        UIManager.put("Table.showHorizontalLines", true);
        UIManager.put("Component.focusColor", new Color(0x8A8A94));
        UIManager.put("Component.focusedBorderColor", new Color(0xBDBDC6));
        UIManager.put("Component.borderColor", new Color(0x2A2A31));
        UIManager.put("TextComponent.background", new Color(0x0E0E12));
        UIManager.put("TextField.background", new Color(0x0E0E12));
        UIManager.put("ComboBox.background", new Color(0x0E0E12));
        UIManager.put("Spinner.background", new Color(0x0E0E12));
        UIManager.put("CheckBox.icon.selectedBackground", new Color(0xF2F2F5));
        UIManager.put("CheckBox.icon.selectedBorderColor", new Color(0xF2F2F5));
        UIManager.put("CheckBox.icon.checkmarkColor", new Color(0x0A0A0C));
        UIManager.put("CheckBox.icon.background", new Color(0x121216));
        UIManager.put("CheckBox.icon.borderColor", new Color(0x4A4A53));
        UIManager.put("CheckBox.icon.hoverBorderColor", new Color(0xD0D0D8));
        UIManager.put("ProgressBar.foreground", new Color(0xF2F2F5));
        UIManager.put("ProgressBar.background", new Color(0x1C1C22));
        UIManager.put("Slider.thumbColor", new Color(0xF2F2F5));
        UIManager.put("Slider.trackValueColor", new Color(0xF2F2F5));
        UIManager.put("PopupMenu.background", new Color(0x0E0E12));
        UIManager.put("PopupMenu.borderColor", new Color(0x2A2A31));
        UIManager.put("MenuItem.selectionBackground", new Color(0x24242B));
        UIManager.put("ToolTip.background", new Color(0x141418));
        UIManager.put("ToolTip.foreground", new Color(0xE8E8EC));
        UIManager.put("Button.default.background", new Color(0xF2F2F5));
        UIManager.put("Button.default.foreground", new Color(0x0A0A0C));
        UIManager.put("Button.default.hoverBackground", new Color(0xFFFFFF));
        UIManager.put("TitlePane.background", new Color(0x000000));
        UIManager.put("TitlePane.inactiveBackground", new Color(0x000000));
    }
}
