package io.github.pymili.realpower.client;

import io.github.pymili.realpower.client.datagen.RealPowerItemTagProvider;
import io.github.pymili.realpower.client.datagen.RealPowerLanguageProvider;
import io.github.pymili.realpower.client.datagen.RealPowerModelProvider;
import io.github.pymili.realpower.client.datagen.RealPowerRecipeProvider;
import net.fabricmc.fabric.api.datagen.v1.DataGeneratorEntrypoint;
import net.fabricmc.fabric.api.datagen.v1.FabricDataGenerator;

public class RealPowerDataGenerator implements DataGeneratorEntrypoint {
	@Override
	public void onInitializeDataGenerator(FabricDataGenerator fabricDataGenerator) {
		FabricDataGenerator.Pack pack = fabricDataGenerator.createPack();

		pack.addProvider(RealPowerModelProvider::new);
		// 默认构造生成 en_us，这里追加 zh_cn
		pack.addProvider(RealPowerLanguageProvider::new);
		pack.addProvider((output, registries) -> new RealPowerLanguageProvider(output, "zh_cn", registries));
		pack.addProvider(RealPowerRecipeProvider::new);
		pack.addProvider(RealPowerItemTagProvider::new);
	}
}
