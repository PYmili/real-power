package io.github.pymili.realpower.client.datagen;

import io.github.pymili.realpower.registry.ModItems;
import net.fabricmc.fabric.api.datagen.v1.FabricDataOutput;
import net.fabricmc.fabric.api.datagen.v1.provider.FabricRecipeProvider;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.recipes.RecipeCategory;
import net.minecraft.data.recipes.RecipeOutput;
import net.minecraft.data.recipes.RecipeProvider;
import net.minecraft.data.recipes.ShapedRecipeBuilder;
import net.minecraft.world.item.Items;

import java.util.concurrent.CompletableFuture;

public class RealPowerRecipeProvider extends FabricRecipeProvider {
	public RealPowerRecipeProvider(FabricDataOutput output, CompletableFuture<HolderLookup.Provider> registriesFuture) {
		super(output, registriesFuture);
	}

	@Override
	public String getName() {
		return "RealPowerRecipeProvider";
	}

	@Override
	protected RecipeProvider createRecipeProvider(HolderLookup.Provider registryLookup, RecipeOutput exporter) {
		return new PowerSwordRecipeProvider(registryLookup, exporter);
	}

	private static final class PowerSwordRecipeProvider extends RecipeProvider {
		PowerSwordRecipeProvider(HolderLookup.Provider registries, RecipeOutput output) {
			super(registries, output);
		}

		@Override
		public void buildRecipes() {
			ShapedRecipeBuilder.shaped(registries.lookupOrThrow(Registries.ITEM), RecipeCategory.COMBAT, ModItems.POWER_SWORD)
					.pattern("A A")
					.pattern("BCB")
					.pattern(" D ")
					.define('A', Items.NETHERITE_INGOT)
					.define('B', Items.BLAZE_ROD)
					.define('C', Items.NETHERITE_SWORD)
					.define('D', Items.NETHER_STAR)
					.unlockedBy("has_nether_star", has(Items.NETHER_STAR))
					.save(output);
		}
	}
}
