package io.github.pymili.realpower.registry;

import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.world.item.CreativeModeTabs;

public final class ModItemGroups {
	private ModItemGroups() {
	}

	public static void initialize() {
		// 将模组物品加入原版物品栏，例如：
		// ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.INGREDIENTS)
		//         .register(entries -> entries.accept(ModItems.EXAMPLE_ITEM));
		// 如需自定义物品栏，用 FabricItemGroup.builder() 构建后注册到 BuiltInRegistries.CREATIVE_MODE_TAB。
		ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.COMBAT)
				.register(entries -> entries.accept(ModItems.POWER_SWORD));
	}
}
