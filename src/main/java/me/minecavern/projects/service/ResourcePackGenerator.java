package me.minecavern.projects.service;

import me.minecavern.projects.MineCavernProjectsPlugin;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Генерирует готовый ресурспак с вертикально убывающим градиентом прозрачности от земли вверх,
 * а также готовые конфиги интеграции для CraftEngine, ItemsAdder, Nexo и Oraxen.
 */
public class ResourcePackGenerator {
    private final MineCavernProjectsPlugin plugin;

    public ResourcePackGenerator(MineCavernProjectsPlugin plugin) {
        this.plugin = plugin;
    }

    public Path generateAll() throws IOException {
        Path root = plugin.getDataFolder().toPath().resolve("resourcepack");
        Path texDir = root.resolve("assets/minecavernprojects/textures/item");
        Path modelDir = root.resolve("assets/minecavernprojects/models/item");
        Path itemDefDir = root.resolve("assets/minecavernprojects/items");
        Files.createDirectories(texDir);
        Files.createDirectories(modelDir);
        Files.createDirectories(itemDefDir);

        // 1. pack.mcmeta (совместимо с 1.21.4+ / 26.3)
        Files.writeString(root.resolve("pack.mcmeta"), """
                {
                  "pack": {
                    "pack_format": 46,
                    "supported_formats": [34, 99],
                    "description": "Bob Litematics — градиентные границы строительных зон"
                  }
                }
                """, StandardCharsets.UTF_8);

        // 2. Генерация RGBA PNG текстур с вертикальным градиентом прозрачности (плотно у земли -> 0% вверху)
        Color buildColor = parseHex(plugin.getConfig().getString("zone-borders.build-color-hex", "#2ECC71"), new Color(46, 204, 113));
        Color storageColor = parseHex(plugin.getConfig().getString("zone-borders.storage-color-hex", "#F1C40F"), new Color(241, 196, 15));

        writeVerticalGradientPng(texDir.resolve("zone_border_build.png"), buildColor);
        writeVerticalGradientPng(texDir.resolve("zone_border_storage.png"), storageColor);

        // 3. Плоские двусторонние модели 1x1 блока (масштабируются ItemDisplay по длине ребра и высоте)
        writePlaneModel(modelDir.resolve("zone_border_build.json"), "minecavernprojects:item/zone_border_build");
        writePlaneModel(modelDir.resolve("zone_border_storage.json"), "minecavernprojects:item/zone_border_storage");

        // 4. Современные Item Model definitions (1.21.4+ / 26.3)
        writeItemDef(itemDefDir.resolve("zone_border_build.json"), "minecavernprojects:item/zone_border_build");
        writeItemDef(itemDefDir.resolve("zone_border_storage.json"), "minecavernprojects:item/zone_border_storage");

        // 5. Готовый конфиг для CraftEngine (достаточно скопировать папку assets/ и этот yml в CraftEngine)
        Files.writeString(root.resolve("craftengine_integration.yml"), """
                # Скопируйте папку assets/minecavernprojects в ваш ресурс-пакет CraftEngine
                # (например, plugins/CraftEngine/resources/minecavern/resourcepack/assets/minecavernprojects)
                # и подключите этот файл, если хотите вызывать границы как CraftEngine-предметы.
                # В Paper 1.21.4+ / 26.3 достаточно просто слить папку assets/minecavernprojects в общий ресурспак
                # CraftEngine / ItemsAdder / Nexo / Oraxen — ItemModel заработает автоматически!
                items:
                  minecavernprojects:zone_border_build:
                    material: paper
                    model:
                      type: minecraft:model
                      path: minecavernprojects:item/zone_border_build
                  minecavernprojects:zone_border_storage:
                    material: paper
                    model:
                      type: minecraft:model
                      path: minecavernprojects:item/zone_border_storage
                """, StandardCharsets.UTF_8);

        return root;
    }

    private void writeVerticalGradientPng(Path out, Color base) throws IOException {
        // Square texture: model UVs are 0..16, so a 16x64 texture only sampled its top
        // rows on some clients and the wall looked a few pixels tall.
        int width = 16;
        int height = 16;
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);

        for (int y = 0; y < height; y++) {
            // Keep the whole wall readable; only the top is softer.
            double t = (double) y / (height - 1);
            double eased = Math.pow(t, 1.35);
            int alpha = (int) Math.round(70 + eased * 165.0);
            int r = base.getRed();
            int g = base.getGreen();
            int b = base.getBlue();
            // Bright edge at the ground.
            if (y >= height - 3) {
                alpha = 245;
                r = Math.min(255, r + 40);
                g = Math.min(255, g + 40);
                b = Math.min(255, b + 40);
            }
            int argb = ((alpha & 0xFF) << 24) | ((r & 0xFF) << 16) | ((g & 0xFF) << 8) | (b & 0xFF);
            for (int x = 0; x < width; x++) {
                img.setRGB(x, y, argb);
            }
        }
        ImageIO.write(img, "PNG", out.toFile());
    }

    private void writePlaneModel(Path out, String textureRef) throws IOException {
        String json = """
                {
                  "textures": {
                    "wall": "%s"
                  },
                  "elements": [
                    {
                      "from": [0, 0, 7.95],
                      "to": [16, 16, 8.05],
                      "shade": false,
                      "faces": {
                        "north": { "uv": [0, 0, 16, 16], "texture": "#wall" },
                        "south": { "uv": [0, 0, 16, 16], "texture": "#wall" }
                      }
                    }
                  ]
                }
                """.formatted(textureRef);
        Files.writeString(out, json, StandardCharsets.UTF_8);
    }

    private void writeItemDef(Path out, String modelRef) throws IOException {
        String json = """
                {
                  "model": {
                    "type": "minecraft:model",
                    "model": "%s"
                  }
                }
                """.formatted(modelRef);
        Files.writeString(out, json, StandardCharsets.UTF_8);
    }

    private Color parseHex(String hex, Color fallback) {
        try {
            return Color.decode(hex.trim());
        } catch (Exception e) {
            return fallback;
        }
    }
}
