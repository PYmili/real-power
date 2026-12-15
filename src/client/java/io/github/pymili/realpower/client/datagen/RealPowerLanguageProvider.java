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
			translationBuilder.add("death.attack.power_sword_backlash", "%1$s 被【力量之剑的反噬】吞噬");
			translationBuilder.add("death.attack.power_sword_backlash.player", "%1$s 在试图逃离 %2$s 时被【力量之剑的反噬】吞噬");
			translationBuilder.add("death.attack.power_sword_backlash.item", "%1$s 被 %2$s 用 %3$s 引发的【力量之剑的反噬】吞噬");
		} else {
			translationBuilder.add("item.real-power.power_sword", "Power Sword");
			translationBuilder.add("tooltip.real-power.power_sword", "Hold right-click to charge and unleash ruin at the cost of your life");
			translationBuilder.add("effect.real-power.frozen", "Frozen");
			translationBuilder.add("death.attack.power_sword_backlash", "%1$s was consumed by the Power Sword's Backlash");
			translationBuilder.add("death.attack.power_sword_backlash.player", "%1$s was consumed by the Power Sword's Backlash while trying to escape %2$s");
			translationBuilder.add("death.attack.power_sword_backlash.item", "%1$s was consumed by the Power Sword's Backlash from %2$s using %3$s");
		}
	}
}
