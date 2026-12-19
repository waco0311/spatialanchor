package com.waco.spatialanchor.block;

import com.waco.spatialanchor.compat.PrayerAnchorHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Prayer Anchor の BlockEntity。
 *
 * <p>ロード時に自分の座標（機体内のプロット座標）を登録し、
 * アンロード/破壊時に登録解除するだけ。tick しない。</p>
 */
public class PrayerAnchorBlockEntity extends BlockEntity {

    public PrayerAnchorBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.PRAYER_ANCHOR.get(), pos, state);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && !level.isClientSide) {
            PrayerAnchorHandler.registerAnchor(level, worldPosition);
        }
    }

    @Override
    public void setRemoved() {
        if (level != null && !level.isClientSide) {
            PrayerAnchorHandler.unregisterAnchor(level, worldPosition);
        }
        super.setRemoved();
    }
}
