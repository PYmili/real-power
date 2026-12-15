package io.github.pymili.realpower.client.datagen;

import net.fabricmc.fabric.api.datagen.v1.FabricDataOutput;
import net.fabricmc.fabric.api.datagen.v1.provider.FabricLanguageProvider;
import net.minecraft.core.HolderLookup;

import java.util.concurrent.CompletableFuture;

public class RealPowerLanguageProvider extends FabricLanguageProvider {
	private final String languageCode;

	public RealPowerLanguageProvider(FabricDataOutput dataOutput, CompletableFuture<HolderLookup.Provider> registryLookup) {
		this(dataOutput, "en_us", registryLookup);
	}

	public RealPowerLanguageProvider(FabricDataOutput dataOutput, String languageCode, CompletableFuture<HolderLookup.Provider> registryLookup) {
		super(dataOutput, languageCode, registryLookup);
		this.languageCode = languageCode;
	}

	@Override
	public void generateTranslations(HolderLookup.Provider registryLookup, TranslationBuilder translationBuilder) {
		if ("zh_cn".equals(languageCode)) {
			translationBuilder.add("item.real-power.power_sword", "力量之剑");
			translationBuilder.add("tooltip.real-power.power_sword", "长按右键蓄力，以生命为代价释放毁灭之力");
			translationBuilder.add("effect.real-power.frozen", "冰封");
		} else {
			translationBuilder.add("item.real-power.power_sword", "Power Sword");
			translationBuilder.add("tooltip.real-power.power_sword", "Hold right-click to charge and unleash ruin at the cost of your life");
			translationBuilder.add("effect.real-power.frozen", "Frozen");
		}
	}
}
