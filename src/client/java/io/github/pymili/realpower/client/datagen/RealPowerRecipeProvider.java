package io.github.pymili.realpower.client.datagen;

import net.fabricmc.fabric.api.datagen.v1.FabricDataOutput;
import net.fabricmc.fabric.api.datagen.v1.provider.FabricRecipeProvider;
import net.minecraft.core.HolderLookup;
import net.minecraft.data.recipes.RecipeOutput;
import net.minecraft.data.recipes.RecipeProvider;

import java.util.concurrent.CompletableFuture;

public class RealPowerRecipeProvider extends FabricRecipeProvider {
	public RealPowerRecipeProvider(FabricDataOutput output, CompletableFuture<HolderLookup.Provider> registriesFuture) {
		super(output, registriesFuture);
	}

	@Override
	protected RecipeProvider createRecipeProvider(HolderLookup.Provider registryLookup, RecipeOutput exporter) {
		return new EmptyRecipeProvider(registryLookup, exporter);
	}

	private static final class EmptyRecipeProvider extends RecipeProvider {
		EmptyRecipeProvider(HolderLookup.Provider registries, RecipeOutput output) {
			super(registries, output);
		}

		@Override
		public void buildRecipes() {
		}
	}
}
