package io.github.pymili.realpower.registry;

import io.github.pymili.realpower.RealPower;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;

import java.util.function.Function;

public final class ModBlocks {
	private ModBlocks() {
	}

	public static void initialize() {
		// 在此注册模组方块，例如：
		// registerWithItem("example_block", Block::new);
	}

	public static <T extends Block> T register(String name, Function<BlockBehaviour.Properties, T> factory) {
		ResourceKey<Block> key = ResourceKey.create(Registries.BLOCK, RealPower.id(name));
		return Registry.register(BuiltInRegistries.BLOCK, key,
				factory.apply(BlockBehaviour.Properties.of().setId(key)));
	}

	public static <T extends Block> T registerWithItem(String name, Function<BlockBehaviour.Properties, T> factory) {
		T block = register(name, factory);
		ModItems.register(name, properties -> new BlockItem(block, properties));
		return block;
	}
}
