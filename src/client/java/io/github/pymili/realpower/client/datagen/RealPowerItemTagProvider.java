package io.github.pymili.realpower.client.datagen;

import io.github.pymili.realpower.registry.ModItems;
import net.fabricmc.fabric.api.datagen.v1.FabricDataOutput;
import net.fabricmc.fabric.api.datagen.v1.provider.FabricTagProvider;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.ItemTags;

import java.util.concurrent.CompletableFuture;

public class RealPowerItemTagProvider extends FabricTagProvider.ItemTagProvider {
	public RealPowerItemTagProvider(FabricDataOutput output, CompletableFuture<HolderLookup.Provider> registriesFuture) {
		super(output, registriesFuture);
	}

	@Override
	protected void addTags(HolderLookup.Provider wrapperLookup) {
		// 让力量之剑能接受原版剑类附魔（锋利、耐久、经验修补等）
		tag(ItemTags.SWORDS).add(BuiltInRegistries.ITEM.getResourceKey(ModItems.POWER_SWORD).orElseThrow());
	}
}
