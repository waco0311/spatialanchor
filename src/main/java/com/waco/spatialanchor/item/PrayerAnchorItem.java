package com.waco.spatialanchor.item;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.block.Block;

import java.util.List;

/**
 * 祈りのアンカーの BlockItem。Shift 長押しで詳細説明を表示する。
 * 説明文は lang の item.spatialanchor.prayer_anchor.tooltip.* から取得。
 */
public class PrayerAnchorItem extends BlockItem {

    private static final int LINES = 4;

    public PrayerAnchorItem(Block block, Item.Properties properties) {
        super(block, properties);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context,
                                List<Component> tooltip, TooltipFlag flag) {
        if (Screen.hasShiftDown()) {
            for (int i = 1; i <= LINES; i++) {
                tooltip.add(Component.translatable("item.spatialanchor.prayer_anchor.tooltip.line" + i)
                        .withStyle(ChatFormatting.GRAY));
            }
        } else {
            tooltip.add(Component.translatable("item.spatialanchor.prayer_anchor.tooltip.hold")
                    .withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC));
        }
        super.appendHoverText(stack, context, tooltip, flag);
    }
}
