package io.github.pymili.realpower.registry;

import io.github.pymili.realpower.RealPower;
import io.github.pymili.realpower.item.PowerSwordItem;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;

import java.util.function.Function;

public final class ModItems {
	private ModItems() {
	}

	public static final PowerSwordItem POWER_SWORD = register("power_sword", properties -> new PowerSwordItem(properties));

	public static void initialize() {
		// 在此注册模组物品，例如：
		// register("example_item", Item::new);
		PowerSwordItem.registerEvents();
	}

	public static <T extends Item> T register(String name, Function<Item.Properties, T> factory) {
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, RealPower.id(name));
		return Registry.register(BuiltInRegistries.ITEM, key, factory.apply(new Item.Properties().setId(key)));
	}
}
