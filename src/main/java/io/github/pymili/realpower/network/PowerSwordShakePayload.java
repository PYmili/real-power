package io.github.pymili.realpower.network;

import io.github.pymili.realpower.RealPower;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * 服务端 -> 客户端：触发力量之剑释放时的屏幕震动。
 *
 * @param level         震动强度等级（2、3、4）
 * @param durationTicks 持续时间（tick）
 */
public record PowerSwordShakePayload(int level, int durationTicks) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<PowerSwordShakePayload> TYPE =
			new CustomPacketPayload.Type<>(RealPower.id("power_sword_shake"));

	public static final StreamCodec<RegistryFriendlyByteBuf, PowerSwordShakePayload> STREAM_CODEC =
			StreamCodec.of(
					(buf, payload) -> {
						buf.writeVarInt(payload.level());
						buf.writeVarInt(payload.durationTicks());
					},
					buf -> new PowerSwordShakePayload(buf.readVarInt(), buf.readVarInt())
			);

	public static void register() {
		PayloadTypeRegistry.playS2C().register(TYPE, STREAM_CODEC);
	}

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
