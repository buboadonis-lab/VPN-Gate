using System.Windows;
using System.Windows.Media;
using Microsoft.Win32;
using Brush = System.Windows.Media.Brush;
using Color = System.Windows.Media.Color;

namespace VPNGate.Windows;

/// <summary>
/// Material Design 3 tonal color tokens anchored on Pantone Color of the Year 2026:
/// PANTONE 11-4201 Cloud Dancer (#F0EEE9).
/// </summary>
public static class ThemePalette
{
    public static bool IsDark { get; private set; }

    public static event Action? ThemeChanged;

    // Light tokens (Cloud Dancer #F0EEE9 canvas)
    private static readonly Color LightBg = Color.FromRgb(0xF0, 0xEE, 0xE9);            // Cloud Dancer
    private static readonly Color LightSurface = Color.FromRgb(0xFA, 0xF9, 0xF6);       // Warm Paper
    private static readonly Color LightSurfaceAlt = Color.FromRgb(0xEA, 0xE7, 0xE0);    // Alabaster Container
    private static readonly Color LightBorder = Color.FromRgb(0xD5, 0xD0, 0xC5);        // Warm OutlineVariant
    private static readonly Color LightPrimary = Color.FromRgb(0x29, 0x52, 0xCC);       // M3 Architectural Cobalt
    private static readonly Color LightOnPrimary = Color.FromRgb(0xFF, 0xFF, 0xFF);
    private static readonly Color LightSuccess = Color.FromRgb(0x1F, 0x6E, 0x58);       // M3 Mineral Sage
    private static readonly Color LightWarning = Color.FromRgb(0x9A, 0x5B, 0x13);       // M3 Terracotta
    private static readonly Color LightDanger = Color.FromRgb(0xBA, 0x1A, 0x1A);        // Official M3 Error
    private static readonly Color LightText = Color.FromRgb(0x1C, 0x1B, 0x19);          // Deep Charcoal Ink
    private static readonly Color LightMuted = Color.FromRgb(0x5B, 0x58, 0x52);         // Warm Graphite
    private static readonly Color LightSelectedItem = Color.FromRgb(0xDC, 0xE3, 0xFA);  // PrimaryContainer

    // Dark tokens (Warm Obsidian + Cloud Dancer #F0EEE9 ink)
    private static readonly Color DarkBg = Color.FromRgb(0x14, 0x14, 0x13);             // Obsidian
    private static readonly Color DarkSurface = Color.FromRgb(0x1D, 0x1D, 0x1B);        // Carbon
    private static readonly Color DarkSurfaceAlt = Color.FromRgb(0x23, 0x22, 0x20);     // Basalt Container
    private static readonly Color DarkBorder = Color.FromRgb(0x3D, 0x3B, 0x36);         // Dark OutlineVariant
    private static readonly Color DarkPrimary = Color.FromRgb(0xB4, 0xC5, 0xFF);        // M3 Tonal Periwinkle
    private static readonly Color DarkOnPrimary = Color.FromRgb(0x10, 0x2B, 0x6D);
    private static readonly Color DarkSuccess = Color.FromRgb(0x7E, 0xD4, 0xBE);        // M3 Soft Sage
    private static readonly Color DarkWarning = Color.FromRgb(0xE5, 0xBA, 0x88);        // M3 Warm Sandstone
    private static readonly Color DarkDanger = Color.FromRgb(0xFF, 0xB4, 0xAB);         // Official M3 Dark Error
    private static readonly Color DarkText = Color.FromRgb(0xF0, 0xEE, 0xE9);           // Cloud Dancer Ink
    private static readonly Color DarkMuted = Color.FromRgb(0xB7, 0xB3, 0xAA);          // Warm Pewter
    private static readonly Color DarkSelectedItem = Color.FromRgb(0x23, 0x3E, 0x8F);   // Dark PrimaryContainer

    public static Color PrimaryColor => IsDark ? DarkPrimary : LightPrimary;
    public static Color OnPrimaryColor => IsDark ? DarkOnPrimary : LightOnPrimary;
    public static Color SuccessColor => IsDark ? DarkSuccess : LightSuccess;
    public static Color WarningColor => IsDark ? DarkWarning : LightWarning;
    public static Color DangerColor => IsDark ? DarkDanger : LightDanger;
    public static Color MutedColor => IsDark ? DarkMuted : LightMuted;
    public static Color TextColor => IsDark ? DarkText : LightText;
    public static Color SurfaceColor => IsDark ? DarkSurface : LightSurface;
    public static Color SurfaceAltColor => IsDark ? DarkSurfaceAlt : LightSurfaceAlt;
    public static Color BorderColor => IsDark ? DarkBorder : LightBorder;

    public static Brush PrimaryBrush => CreateBrush(PrimaryColor);
    public static Brush OnPrimaryBrush => CreateBrush(OnPrimaryColor);
    public static Brush SuccessBrush => CreateBrush(SuccessColor);
    public static Brush WarningBrush => CreateBrush(WarningColor);
    public static Brush DangerBrush => CreateBrush(DangerColor);
    public static Brush MutedBrush => CreateBrush(MutedColor);
    public static Brush TextBrush => CreateBrush(TextColor);

    public static Brush StatusBadgeBg(Color fg) =>
        CreateBrush(Color.FromArgb(IsDark ? (byte)42 : (byte)32, fg.R, fg.G, fg.B));

    public static bool DetectWindowsDarkMode()
    {
        try
        {
            using var key = Registry.CurrentUser.OpenSubKey(@"Software\Microsoft\Windows\CurrentVersion\Themes\Personalize");
            var val = key?.GetValue("AppsUseLightTheme");
            if (val is int i) return i == 0;
        }
        catch { }
        return false; // Default to Cloud Dancer (#F0EEE9) Light when unknown
    }

    public static void Apply(bool dark)
    {
        IsDark = dark;
        var res = System.Windows.Application.Current?.Resources;
        if (res is null) return;

        res["BgBrush"] = CreateBrush(dark ? DarkBg : LightBg);
        res["SurfaceBrush"] = CreateBrush(dark ? DarkSurface : LightSurface);
        res["SurfaceAltBrush"] = CreateBrush(dark ? DarkSurfaceAlt : LightSurfaceAlt);
        res["BorderBrushDark"] = CreateBrush(dark ? DarkBorder : LightBorder);
        res["PrimaryBrush"] = CreateBrush(dark ? DarkPrimary : LightPrimary);
        res["OnPrimaryBrush"] = CreateBrush(dark ? DarkOnPrimary : LightOnPrimary);
        res["EmeraldBrush"] = CreateBrush(dark ? DarkSuccess : LightSuccess);
        res["AmberBrush"] = CreateBrush(dark ? DarkWarning : LightWarning);
        res["RoseBrush"] = CreateBrush(dark ? DarkDanger : LightDanger);
        res["DangerFillBrush"] = CreateBrush(Color.FromRgb(0xBA, 0x1A, 0x1A));
        res["DangerHoverBrush"] = CreateBrush(Color.FromRgb(0x93, 0x00, 0x0A));
        res["TextBrush"] = CreateBrush(dark ? DarkText : LightText);
        res["MutedTextBrush"] = CreateBrush(dark ? DarkMuted : LightMuted);
        res["SelectedItemBrush"] = CreateBrush(dark ? DarkSelectedItem : LightSelectedItem);
        res["HoverItemBrush"] = CreateBrush(dark ? Color.FromRgb(0x2D, 0x2C, 0x29) : Color.FromRgb(0xE2, 0xDE, 0xD5));

        ThemeChanged?.Invoke();
    }

    private static SolidColorBrush CreateBrush(Color c)
    {
        var b = new SolidColorBrush(c);
        b.Freeze();
        return b;
    }
}
