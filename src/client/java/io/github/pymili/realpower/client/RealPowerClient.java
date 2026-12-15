package io.github.pymili.realpower.client;

import io.github.pymili.realpower.client.shake.ClientShakeState;
import io.github.pymili.realpower.network.PowerSwordShakePayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

public class RealPowerClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		ClientPlayNetworking.registerGlobalReceiver(PowerSwordShakePayload.TYPE,
				(payload, context) -> ClientShakeState.start(payload.level(), payload.durationTicks()));

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (client.player == null) {
				ClientShakeState.reset();
			} else {
				ClientShakeState.tick();
			}
		});
	}
}
