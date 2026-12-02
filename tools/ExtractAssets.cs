using System;
using System.Collections.Generic;
using System.Drawing;
using System.Drawing.Imaging;
using System.IO;

internal sealed class AssetExtractor
{
    private readonly HashSet<int> checkerboardColors = new HashSet<int>();
    private readonly HashSet<int> itemPanelColors = new HashSet<int>();
    private readonly string outputRoot;
    private int writtenAssets;

    private AssetExtractor(string outputRoot)
    {
        this.outputRoot = outputRoot;
    }

    private static int Main(string[] args)
    {
        if (args.Length == 4 && args[0] == "--verify-assets")
        {
            return VerifyAssets(args[1], args[2], args[3]);
        }

        if (args.Length != 3)
        {
            Console.Error.WriteLine("Usage: ExtractAssets <characters-and-terrain.png> <items.png> <output-directory> | --verify-assets <directory> <characters-and-terrain.png> <items.png>");
            return 2;
        }

        try
        {
            using (Bitmap characterSheet = new Bitmap(args[0]))
            using (Bitmap itemSheet = new Bitmap(args[1]))
            {
                if (characterSheet.Width != 1024 || characterSheet.Height != 1024 ||
                    itemSheet.Width != 1024 || itemSheet.Height != 1024)
                {
                    throw new InvalidDataException("Both source sheets must be 1024 by 1024 pixels.");
                }

                AssetExtractor extractor = new AssetExtractor(args[2]);
                extractor.AddCheckerboardColors(characterSheet);
                extractor.AddCheckerboardColors(itemSheet);
                extractor.AddSolidPanelColors(itemSheet);
                extractor.ExportCharacterSheet(characterSheet);
                extractor.ExportItemSheet(itemSheet);
                Console.WriteLine("Exported " + extractor.writtenAssets + " transparent assets to " + Path.GetFullPath(args[2]));
                return 0;
            }
        }
        catch (Exception exception)
        {
            Console.Error.WriteLine(exception.Message);
            return 1;
        }
    }

    private static int VerifyAssets(string assetRoot, string characterSheetPath, string itemSheetPath)
    {
        string[] paths = Directory.GetFiles(assetRoot, "*.png", SearchOption.AllDirectories);
        int transparentAssets = 0;
        int missingTransparency = 0;
        int transparentPixels = 0;
        int opaqueBackgroundPixels = 0;
        Dictionary<string, Size> frameSizes = new Dictionary<string, Size>();
        int mismatchedFrameGroups = 0;
        AssetExtractor extractor = new AssetExtractor(assetRoot);
        using (Bitmap characterSheet = new Bitmap(characterSheetPath))
        using (Bitmap itemSheet = new Bitmap(itemSheetPath))
        {
            extractor.AddCheckerboardColors(characterSheet);
            extractor.AddCheckerboardColors(itemSheet);
            extractor.AddSolidPanelColors(itemSheet);
        }

        foreach (string path in paths)
        {
            bool itemAsset = path.IndexOf("\\items\\", StringComparison.OrdinalIgnoreCase) >= 0;
            using (Bitmap bitmap = new Bitmap(path))
            {
                int clearPixels = 0;
                for (int y = 0; y < bitmap.Height; y++)
                {
                    for (int x = 0; x < bitmap.Width; x++)
                    {
                        Color color = bitmap.GetPixel(x, y);
                        if (color.A == 0)
                        {
                            clearPixels++;
                        }
                        else if (extractor.IsBackground(color, itemAsset))
                        {
                            opaqueBackgroundPixels++;
                        }
                    }
                }

                transparentPixels += clearPixels;
                if (clearPixels > 0)
                {
                    transparentAssets++;
                }
                else if (path.IndexOf("\\terrain\\", StringComparison.OrdinalIgnoreCase) < 0)
                {
                    missingTransparency++;
                    Console.WriteLine("No transparent pixels: " + path);
                }

                string fileName = Path.GetFileNameWithoutExtension(path);
                if (fileName.Length == 2 && Char.IsDigit(fileName[0]) && Char.IsDigit(fileName[1]))
                {
                    string group = Path.GetDirectoryName(path);
                    Size size = new Size(bitmap.Width, bitmap.Height);
                    if (frameSizes.ContainsKey(group) && frameSizes[group] != size)
                    {
                        mismatchedFrameGroups++;
                        Console.WriteLine("Frame size mismatch: " + group);
                    }
                    else
                    {
                        frameSizes[group] = size;
                    }
                }
            }
        }

        Console.WriteLine("PNG files: " + paths.Length + "; transparent PNGs: " + transparentAssets +
                          "; transparent pixels: " + transparentPixels + "; opaque keyed-background pixels: " + opaqueBackgroundPixels +
                          "; mismatched frame groups: " + mismatchedFrameGroups);
        return paths.Length > 0 && missingTransparency == 0 && opaqueBackgroundPixels == 0 && mismatchedFrameGroups == 0 ? 0 : 1;
    }

    private void AddCheckerboardColors(Bitmap sheet)
    {
        Dictionary<int, int> counts = new Dictionary<int, int>();
        for (int y = 0; y < 10; y++)
        {
            for (int x = 0; x < 512; x++)
            {
                Color color = sheet.GetPixel(x, y);
                int rgb = color.ToArgb();
                if (!counts.ContainsKey(rgb))
                {
                    counts[rgb] = 0;
                }
                counts[rgb]++;
            }
        }

        List<KeyValuePair<int, int>> colors = new List<KeyValuePair<int, int>>(counts);
        colors.Sort(delegate(KeyValuePair<int, int> left, KeyValuePair<int, int> right)
        {
            return right.Value.CompareTo(left.Value);
        });

        int added = 0;
        foreach (KeyValuePair<int, int> entry in colors)
        {
            Color color = Color.FromArgb(entry.Key);
            if (Math.Abs(color.R - color.G) <= 2 && Math.Abs(color.G - color.B) <= 2)
            {
                checkerboardColors.Add(entry.Key);
                added++;
                if (added == 2)
                {
                    return;
                }
            }
        }

        throw new InvalidDataException("Could not identify both checkerboard colors in the source sheet.");
    }

    private void AddSolidPanelColors(Bitmap sheet)
    {
        Dictionary<int, int> counts = new Dictionary<int, int>();
        for (int x = 0; x < sheet.Width; x++)
        {
            CountColor(counts, sheet.GetPixel(x, 0));
            CountColor(counts, sheet.GetPixel(x, sheet.Height - 1));
        }
        for (int y = 0; y < sheet.Height; y++)
        {
            CountColor(counts, sheet.GetPixel(0, y));
            CountColor(counts, sheet.GetPixel(sheet.Width - 1, y));
        }

        foreach (KeyValuePair<int, int> entry in counts)
        {
            if (entry.Value >= 3 && !checkerboardColors.Contains(entry.Key))
            {
                itemPanelColors.Add(entry.Key);
            }
        }
    }

    private static void CountColor(Dictionary<int, int> counts, Color color)
    {
        int rgb = color.ToArgb();
        if (!counts.ContainsKey(rgb))
        {
            counts[rgb] = 0;
        }
        counts[rgb]++;
    }

    private void ExportCharacterSheet(Bitmap sheet)
    {
        AddFrames(sheet, "characters/knight/walk", 0, 0, 102, 125, 5, true);
        AddFrames(sheet, "enemies/slime/bounce", 512, 0, 128, 125, 4, true);
        AddFramesAt(sheet, "characters/knight/attack", new int[] { 0, 118, 269, 400, 520 }, 160, 120, 125, true);
        AddFrames(sheet, "enemies/slime/idle", 0, 309, 128, 110, 4, true);
        AddFrames(sheet, "enemies/slime/defeat", 512, 309, 128, 110, 4, true);
        AddFrames(sheet, "enemies/goblin/run", 0, 425, 102, 95, 4, true);
        AddFrames(sheet, "enemies/goblin/attack", 512, 425, 102, 95, 5, true);
        AddFrames(sheet, "enemies/goblin/hurt-defeat", 512, 554, 102, 70, 5, true, new Rectangle(686, 612, 168, 12));

        AddAsset(sheet, "terrain/grass-dirt/tile_01.png", 0, 716, 102, 104, true, true, false);
        AddAsset(sheet, "terrain/grass-dirt/tile_02.png", 102, 716, 308, 104, true, true, false);
        AddAsset(sheet, "terrain/grass-dirt/tile_03.png", 410, 716, 102, 104, true, true, false);
        AddAsset(sheet, "terrain/grass-dirt/tile_04.png", 0, 820, 102, 102, true, true, false);
        AddAsset(sheet, "terrain/grass-dirt/tile_05.png", 102, 820, 308, 102, true, true, false);
        AddAsset(sheet, "terrain/grass-dirt/tile_06.png", 410, 820, 102, 102, true, true, false);
        AddAsset(sheet, "terrain/cave/scene.png", 512, 716, 512, 206, true, true, false);
    }

    private void ExportItemSheet(Bitmap sheet)
    {
        for (int row = 0; row < 4; row++)
        {
            for (int column = 0; column < 5; column++)
            {
                string path = "items/weapons/swords/variant_" + (row * 5 + column + 1).ToString("D2") + ".png";
                AddAsset(sheet, path, column * 102, row * 102, 102, 102, true, false, true);
            }
        }

        for (int row = 0; row < 5; row++)
        {
            for (int column = 0; column < 5; column++)
            {
                string path = "items/equipment/grid/row_" + (row + 1).ToString("D2") + "_item_" + (column + 1).ToString("D2") + ".png";
                AddAsset(sheet, path, 512 + column * 102, row * 102, 102, 102, true, false, true);
            }
        }

        AddGridAssets(sheet, "items/potions", 0, 520, 6, 3, 85, 102, 17);
        AddGridAssets(sheet, "items/ui-and-effects", 512, 520, 6, 2, 85, 102, 12);
        AddGridAssets(sheet, "items/coins-and-stacks/row_01", 512, 716, 6, 1, 85, 102, 6);
        AddGridAssets(sheet, "items/coins-and-stacks/row_02", 0, 818, 12, 1, 85, 102, 12);
    }

    private void AddFrames(Bitmap sheet, string directory, int x, int y, int width, int height, int count, bool removeBackground, Rectangle? excludedSourceArea = null)
    {
        for (int frame = 0; frame < count; frame++)
        {
            AddAsset(sheet, directory + "/" + frame.ToString("D2") + ".png", x + frame * width, y, width, height, removeBackground, true, false, excludedSourceArea);
        }
    }

    private void AddFramesAt(Bitmap sheet, string directory, int[] starts, int y, int width, int height, bool removeBackground)
    {
        for (int frame = 0; frame < starts.Length; frame++)
        {
            AddAsset(sheet, directory + "/" + frame.ToString("D2") + ".png", starts[frame], y, width, height, removeBackground, true, false);
        }
    }

    private void AddGridAssets(Bitmap sheet, string directory, int x, int y, int columns, int rows, int cellWidth, int cellHeight, int maxAssets)
    {
        int added = 0;
        for (int row = 0; row < rows && added < maxAssets; row++)
        {
            for (int column = 0; column < columns && added < maxAssets; column++)
            {
                int left = x + column * cellWidth;
                int width = Math.Min(cellWidth, sheet.Width - left);
                string path = directory + "/row_" + (row + 1).ToString("D2") + "_item_" + (column + 1).ToString("D2") + ".png";
                if (AddAsset(sheet, path, left, y + row * cellHeight, width, cellHeight, true, false, true))
                {
                    added++;
                }
            }
        }
    }

    private bool AddAsset(Bitmap sheet, string relativePath, int x, int y, int width, int height, bool removeBackground, bool preserveCanvas, bool itemSheet, Rectangle? excludedSourceArea = null)
    {
        using (Bitmap crop = new Bitmap(width, height, PixelFormat.Format32bppArgb))
        {
            for (int cropY = 0; cropY < height; cropY++)
            {
                for (int cropX = 0; cropX < width; cropX++)
                {
                    Color color = sheet.GetPixel(x + cropX, y + cropY);
                    if (excludedSourceArea.HasValue && excludedSourceArea.Value.Contains(x + cropX, y + cropY))
                    {
                        color = Color.FromArgb(0, color.R, color.G, color.B);
                    }
                    else if (removeBackground && IsBackground(color, itemSheet))
                    {
                        color = Color.FromArgb(0, color.R, color.G, color.B);
                    }
                    crop.SetPixel(cropX, cropY, color);
                }
            }

            Rectangle bounds = preserveCanvas ? new Rectangle(0, 0, width, height) : FindContentBounds(crop);
            if (bounds.Width == 0 || bounds.Height == 0)
            {
                return false;
            }

            string destination = Path.Combine(outputRoot, relativePath.Replace('/', Path.DirectorySeparatorChar));
            string directory = Path.GetDirectoryName(destination);
            Directory.CreateDirectory(directory);
            using (Bitmap output = crop.Clone(bounds, PixelFormat.Format32bppArgb))
            {
                output.Save(destination, ImageFormat.Png);
            }
            writtenAssets++;
            return true;
        }
    }

    private bool IsBackground(Color color, bool itemSheet)
    {
        if (color.A == 0)
        {
            return true;
        }

        foreach (int background in checkerboardColors)
        {
            Color key = Color.FromArgb(background);
            if (Math.Abs(color.R - key.R) <= 1 && Math.Abs(color.G - key.G) <= 1 && Math.Abs(color.B - key.B) <= 1)
            {
                return true;
            }
        }
        if (itemSheet)
        {
            foreach (int panelColor in itemPanelColors)
            {
                Color key = Color.FromArgb(panelColor);
                if (Math.Abs(color.R - key.R) <= 1 && Math.Abs(color.G - key.G) <= 1 && Math.Abs(color.B - key.B) <= 1)
                {
                    return true;
                }
            }
        }
        return false;
    }

    private static Rectangle FindContentBounds(Bitmap bitmap)
    {
        int left = bitmap.Width;
        int top = bitmap.Height;
        int right = -1;
        int bottom = -1;
        for (int y = 0; y < bitmap.Height; y++)
        {
            for (int x = 0; x < bitmap.Width; x++)
            {
                if (bitmap.GetPixel(x, y).A != 0)
                {
                    left = Math.Min(left, x);
                    top = Math.Min(top, y);
                    right = Math.Max(right, x);
                    bottom = Math.Max(bottom, y);
                }
            }
        }
        return right < left || bottom < top ? Rectangle.Empty : Rectangle.FromLTRB(left, top, right + 1, bottom + 1);
    }
}