package com.shutter_rig;

import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.MapColor;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.resource.featuretoggle.FeatureFlags;
import net.minecraft.screen.ScreenHandlerType;
import net.minecraft.sound.BlockSoundGroup;

import com.shutter_rig.workbench.OpticsWorkbenchBlock;
import com.shutter_rig.workbench.WorkbenchScreenHandler;

/** 블록 · 블록 아이템 · 화면 핸들러 등록. */
public final class ModBlocks {
	/** 광학 작업대: 카메라 바디·부착물·부품을 광물로 제작 (TaCZ 제작대 방식). */
	public static final OpticsWorkbenchBlock OPTICS_WORKBENCH = Registry.register(Registries.BLOCK, ShutterRigMod.id("optics_workbench"),
			new OpticsWorkbenchBlock(AbstractBlock.Settings.create().mapColor(MapColor.IRON_GRAY).strength(2.5f, 6.0f)
					.sounds(BlockSoundGroup.METAL).nonOpaque()));
	public static final Item OPTICS_WORKBENCH_ITEM = Registry.register(Registries.ITEM, ShutterRigMod.id("optics_workbench"),
			new BlockItem(OPTICS_WORKBENCH, new Item.Settings()));

	public static final ScreenHandlerType<WorkbenchScreenHandler> WORKBENCH_SCREEN = Registry.register(Registries.SCREEN_HANDLER,
			ShutterRigMod.id("optics_workbench"), new ScreenHandlerType<>(WorkbenchScreenHandler::new, FeatureFlags.VANILLA_FEATURES));

	private ModBlocks() {
	}

	public static void register() {
	}
}
