package com.waco.spatialanchor.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * Prayer Anchor（祈りのアンカー）
 *
 * <p>Sable のディメンション再接続バグの応急処置ブロック。
 * 物理オブジェクト（機体）に設置しておくだけで機能する。動力不要・tick処理なし。</p>
 *
 * <p>実際の処理は {@link com.waco.spatialanchor.compat.PrayerAnchorHandler} が行う。
 * このブロックは BlockEntity を通して「この機体は保護対象」と登録するだけ。</p>
 */
public class PrayerAnchorBlock extends Block implements EntityBlock {

    public PrayerAnchorBlock(Properties properties) {
        super(properties);
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new PrayerAnchorBlockEntity(pos, state);
    }
}
