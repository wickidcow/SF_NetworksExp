package com.balugaq.netex.utils;

import io.github.bakedlibs.dough.collections.Pair;
import io.github.sefiraat.networks.compatibility.ItemMetadataCompatibility;
import lombok.experimental.UtilityClass;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.MapMeta;
import org.bukkit.map.MapCanvas;
import org.bukkit.map.MapRenderer;
import org.bukkit.map.MapView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.Map;

@UtilityClass
public class MapUtil {
    public static final Map<String, MapView> MAP_VIEWS = new HashMap<>();

    public static @NotNull Pair<ItemStack, MapView> getImageItem(@NotNull String imagePath) {
        ItemStack map = new ItemStack(Material.FILLED_MAP);
        MapView view = apply(map, imagePath);
        return new Pair<>(map, view);
    }

    public static @Nullable MapView apply(@NotNull ItemStack map, @NotNull String imagePath) {
        if (map.getItemMeta() instanceof MapMeta meta) {
            if (MAP_VIEWS.containsKey(imagePath)) {
                MapView view = MAP_VIEWS.get(imagePath);
                meta.setMapView(view);
                map.setItemMeta(meta);
                return view;
            }

            MapView view;
            if (!meta.hasMapView()) {
                view = Bukkit.createMap(Bukkit.getWorlds().get(0));
            } else {
                view = meta.getMapView();
                if (view == null) {
                    view = Bukkit.createMap(Bukkit.getWorlds().get(0));
                }
            }

            BufferedImage finalImage = resizeImage(ImageUtil.getImage(imagePath), 128, 128);
            view.addRenderer(new MapRenderer() {
                @Override
                public void render(@NotNull MapView mapView, @NotNull MapCanvas mapCanvas, @NotNull Player player) {
                    mapCanvas.drawImage(0, 0, finalImage);
                }
            });
            view.setScale(MapView.Scale.FARTHEST);
            view.setLocked(true);
            meta.setMapView(view);
            MAP_VIEWS.put(imagePath, view);
            meta.setScaling(true);
            ItemMetadataCompatibility.setMapColor(meta, org.bukkit.Color.GREEN);
            map.setItemMeta(meta);
            return view;
        }

        return null;
    }

    public static @NotNull BufferedImage resizeImage(BufferedImage original, int targetWidth, int targetHeight) {
        BufferedImage resized = new BufferedImage(targetWidth, targetHeight, BufferedImage.TYPE_INT_RGB);
        Graphics2D g2d = resized.createGraphics();
        g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g2d.drawImage(original, 0, 0, targetWidth, targetHeight, null);
        g2d.dispose();
        return resized;
    }
}
