package com.waco.spatialanchor.compat;

import com.waco.spatialanchor.SpatialAnchorMod;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Prayer Anchor の本体処理。
 *
 * <h2>背景（Sable のバグ）</h2>
 * <p>オーバーワールド以外で機体に乗ったまま切断→再接続すると、変な場所に飛ばされる
 * （Sable issue #919）。再接続時に機体がまだロードされておらず、
 * 機体内のプロット座標（約2000万ブロック先）がそのまま使われるのが原因と推測。</p>
 *
 * <h2>対策</h2>
 * <ol>
 *   <li>ログアウト時: Prayer Anchor 付きの機体に乗っていれば、
 *       「機体内のプロット座標」と「ワールド座標（予備）」を保存</li>
 *   <li>ログイン時: まず予備のワールド座標にTP（周辺チャンク＝機体をロードさせる）</li>
 *   <li>機体がロードされたら、プロット座標を現在のワールド座標に変換してTP
 *       （機体が動いていても乗っていた位置に戻る）</li>
 *   <li>一定時間内に機体が見つからなければ、予備のワールド座標のまま終了</li>
 * </ol>
 */
@EventBusSubscriber(modid = SpatialAnchorMod.MOD_ID)
public class PrayerAnchorHandler {

    private PrayerAnchorHandler() {}

    /** 保存用 NBT キー（プレイヤーの persistent data に入れる） */
    private static final String TAG = SpatialAnchorMod.MOD_ID + ":prayer_anchor";

    /** 機体を待つ最大 tick 数（20tick = 1秒） */
    private static final int WAIT_TICKS = 200;

    /** 待機中にプレイヤーが予備座標からこれ以上ずれたら引き戻す（ブロック） */
    private static final double HOLD_RADIUS = 2.0;

    // ═══════════════════════════════════════════════════════════════════════
    // 設置済み Prayer Anchor の登録（ディメンション → プロット座標）
    // ═══════════════════════════════════════════════════════════════════════

    private static final Map<ResourceKey<Level>, Set<BlockPos>> ANCHORS = new HashMap<>();

    public static void registerAnchor(Level level, BlockPos pos) {
        ANCHORS.computeIfAbsent(level.dimension(), k -> new HashSet<>()).add(pos.immutable());
    }

    public static void unregisterAnchor(Level level, BlockPos pos) {
        Set<BlockPos> set = ANCHORS.get(level.dimension());
        if (set != null) set.remove(pos);
    }

    /** 指定機体上に Prayer Anchor が1つでもあるか */
    private static boolean hasPrayerAnchor(ServerLevel level, SubLevel subLevel) {
        Set<BlockPos> set = ANCHORS.get(level.dimension());
        if (set == null) return false;
        for (BlockPos pos : set) {
            if (getSubLevelAt(level, Vec3.atCenterOf(pos)) == subLevel) return true;
        }
        return false;
    }

    /** プロット座標を含む機体を返す（未ロードなら null） */
    private static SubLevel getSubLevelAt(Level level, Vec3 plotPos) {
        try {
            var access = SableCompanion.INSTANCE.getContaining(level, plotPos);
            return access instanceof SubLevel sl ? sl : null;
        } catch (Exception e) {
            return null;
        }
    }

    // ═══════════════════════════════════════════════════════════════════════
    // ログアウト: 位置を保存
    // ═══════════════════════════════════════════════════════════════════════

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        CompoundTag data = player.getPersistentData();
        data.remove(TAG); // 古い保存は毎回消す

        ServerLevel level = player.serverLevel();
        if (level.dimension() == Level.OVERWORLD) return; // オーバーワールドは Sable 側で正常

        SubLevel subLevel;
        try {
            subLevel = Sable.HELPER.getTrackingSubLevel(player);
        } catch (Exception e) {
            return;
        }
        if (subLevel == null || !hasPrayerAnchor(level, subLevel)) return;

        Vec3 world = player.position();
        Vec3 plot = subLevel.logicalPose().transformPositionInverse(world);

        CompoundTag tag = new CompoundTag();
        tag.putString("Dim", level.dimension().location().toString());
        tag.putDouble("PX", plot.x);
        tag.putDouble("PY", plot.y);
        tag.putDouble("PZ", plot.z);
        tag.putDouble("WX", world.x);
        tag.putDouble("WY", world.y);
        tag.putDouble("WZ", world.z);
        tag.putFloat("Yaw", player.getYRot());
        tag.putFloat("Pitch", player.getXRot());
        data.put(TAG, tag);

        SpatialAnchorMod.LOGGER.debug("[PrayerAnchor] Saved logout position of {}: plot={}, world={}",
                player.getGameProfile().getName(), plot, world);
    }

    // ═══════════════════════════════════════════════════════════════════════
    // ログイン: 復帰待ちに登録
    // ═══════════════════════════════════════════════════════════════════════

    private static final class Pending {
        final ResourceKey<Level> dim;
        final Vec3 plot;
        final Vec3 fallback;
        final float yaw, pitch;
        int ticksLeft = WAIT_TICKS;
        boolean fallbackDone = false;

        Pending(ResourceKey<Level> dim, Vec3 plot, Vec3 fallback, float yaw, float pitch) {
            this.dim = dim;
            this.plot = plot;
            this.fallback = fallback;
            this.yaw = yaw;
            this.pitch = pitch;
        }
    }

    private static final Map<UUID, Pending> PENDING = new HashMap<>();

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        CompoundTag data = player.getPersistentData();
        if (!data.contains(TAG)) return;

        CompoundTag tag = data.getCompound(TAG);
        data.remove(TAG);

        ResourceKey<Level> dim = ResourceKey.create(Registries.DIMENSION,
                ResourceLocation.parse(tag.getString("Dim")));
        PENDING.put(player.getUUID(), new Pending(
                dim,
                new Vec3(tag.getDouble("PX"), tag.getDouble("PY"), tag.getDouble("PZ")),
                new Vec3(tag.getDouble("WX"), tag.getDouble("WY"), tag.getDouble("WZ")),
                tag.getFloat("Yaw"),
                tag.getFloat("Pitch")));
    }

    // ═══════════════════════════════════════════════════════════════════════
    // 毎 tick: 機体がロードされるまで待って TP
    // ═══════════════════════════════════════════════════════════════════════

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (PENDING.isEmpty()) return;
        MinecraftServer server = event.getServer();

        Iterator<Map.Entry<UUID, Pending>> it = PENDING.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Pending> e = it.next();
            ServerPlayer player = server.getPlayerList().getPlayer(e.getKey());
            Pending p = e.getValue();

            if (player == null) { it.remove(); continue; } // 再度切断された

            ServerLevel level = server.getLevel(p.dim);
            if (level == null) { it.remove(); continue; } // ディメンションが消えた

            // 1. まず予備のワールド座標へ（機体のあるチャンクをロードさせる）
            if (!p.fallbackDone) {
                teleport(player, level, p.fallback, p);
                p.fallbackDone = true;
                continue;
            }

            // 2. 機体がロードされていれば、乗っていた位置へ
            SubLevel subLevel = getSubLevelAt(level, p.plot);
            if (subLevel != null) {
                Vec3 target = subLevel.logicalPose().transformPosition(p.plot);
                teleport(player, level, target, p);
                player.sendSystemMessage(Component.translatable("message.spatialanchor.prayer_anchor.returned"));
                SpatialAnchorMod.LOGGER.debug("[PrayerAnchor] Returned {} to ship at {}",
                        player.getGameProfile().getName(), target);
                it.remove();
                continue;
            }

            // 3. 時間切れ → 予備座標のまま終了
            if (--p.ticksLeft <= 0) {
                player.sendSystemMessage(Component.translatable("message.spatialanchor.prayer_anchor.lost"));
                it.remove();
                continue;
            }

            // 待機中は予備座標に留める（落下・奈落対策）
            player.fallDistance = 0;
            if (player.level() != level || player.position().distanceTo(p.fallback) > HOLD_RADIUS) {
                teleport(player, level, p.fallback, p);
            } else {
                player.setDeltaMovement(Vec3.ZERO);
            }
        }
    }

    private static void teleport(ServerPlayer player, ServerLevel level, Vec3 pos, Pending p) {
        player.fallDistance = 0;
        player.setDeltaMovement(Vec3.ZERO);
        player.teleportTo(level, pos.x, pos.y, pos.z, p.yaw, p.pitch);
    }
}
