package com.shutter_rig.workbench;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.sound.SoundCategory;
import net.minecraft.text.Text;

import com.shutter_rig.ModItems;
import com.shutter_rig.ModSounds;
import com.shutter_rig.RigState;

/**
 * 광학 작업대 레시피 (서버·클라이언트 공용, 코드로 정의).
 *
 * <p>재료는 광물 위주: 철·구리·금 주괴, 석영, 자수정, 레드스톤, 청금석, 에메랄드, 발광석, 다이아몬드, 석탄.
 * 부품(렌즈 엘리먼트·셔터 유닛·이미지 센서 등)을 먼저 만들고, 그것으로 바디·부착물을 만드는 2단계 구조입니다.
 */
public final class WorkbenchRecipes {
	public enum Category {
		BODY("body"), LENS("lens"), FLASH("flash"), GRIP("grip"), FINDER("finder"), FILTER("filter"), PARTS("parts");

		public final String key;

		Category(String key) {
			this.key = key;
		}

		public Text title() {
			return Text.translatable("workbench.shutter_rig.category." + this.key);
		}
	}

	public record Ingredient(Item item, int count) {
	}

	public record Recipe(String id, Category category, Item result, int count, List<Ingredient> ingredients) {
		public ItemStack resultStack() {
			ItemStack s = new ItemStack(this.result, this.count);
			if (this.result instanceof com.shutter_rig.CameraBodyItem) {
				RigState.ensureInitialized(s);   // 바디에는 기본 렌즈(18-50)가 끼워져 나옴
			}
			return s;
		}
	}

	private static final Map<String, Recipe> BY_ID = new LinkedHashMap<>();
	private static List<Recipe> all;

	private WorkbenchRecipes() {
	}

	private static void add(Category cat, Item result, int count, Object... pairs) {
		List<Ingredient> list = new ArrayList<>();
		for (int i = 0; i < pairs.length; i += 2) {
			list.add(new Ingredient((Item) pairs[i], (Integer) pairs[i + 1]));
		}
		String id = net.minecraft.registry.Registries.ITEM.getId(result).getPath();
		BY_ID.put(id, new Recipe(id, cat, result, count, List.copyOf(list)));
	}

	private static synchronized void ensure() {
		if (all != null) {
			return;
		}
		// --- 부품 -----------------------------------------------------------------------------
		add(Category.PARTS, ModItems.OPTICAL_GLASS_BLANK, 2, Items.GLASS, 2, Items.QUARTZ, 1);
		add(Category.PARTS, ModItems.LENS_ELEMENT, 1, ModItems.OPTICAL_GLASS_BLANK, 1, Items.AMETHYST_SHARD, 1);
		add(Category.PARTS, ModItems.APERTURE_BLADE, 4, Items.IRON_INGOT, 1, Items.COAL, 1);
		add(Category.PARTS, ModItems.LENS_HELICOID, 2, Items.COPPER_INGOT, 2, Items.GOLD_NUGGET, 3);
		add(Category.PARTS, ModItems.SHUTTER_UNIT, 1, Items.IRON_INGOT, 2, ModItems.APERTURE_BLADE, 4, Items.REDSTONE, 2);
		add(Category.PARTS, ModItems.IMAGE_SENSOR, 1, Items.QUARTZ, 2, Items.GOLD_INGOT, 1, Items.REDSTONE, 1,
				Items.EMERALD, 1, Items.LAPIS_LAZULI, 1);   // 빨강·초록·파랑 컬러 필터
		// --- 바디 -----------------------------------------------------------------------------
		add(Category.BODY, ModItems.CAMERA_BODY, 1, Items.IRON_INGOT, 6, Items.COPPER_INGOT, 2, ModItems.SHUTTER_UNIT, 1,
				ModItems.IMAGE_SENSOR, 1, Items.TINTED_GLASS, 1, Items.DIAMOND, 1, Items.COAL, 2);
		add(Category.BODY, ModItems.CAMERA_BODY_FF, 1, Items.IRON_INGOT, 8, Items.COPPER_INGOT, 2, ModItems.SHUTTER_UNIT, 1,
				ModItems.IMAGE_SENSOR, 2, Items.TINTED_GLASS, 1, Items.DIAMOND, 2, Items.COAL, 2);
		add(Category.BODY, ModItems.CAMERA_BODY_VLOG, 1, Items.IRON_INGOT, 4, Items.COPPER_INGOT, 3, ModItems.SHUTTER_UNIT, 1,
				ModItems.IMAGE_SENSOR, 1, Items.REDSTONE, 4, Items.COAL, 2);
		add(Category.BODY, ModItems.CAMERA_BODY_FILM, 1, Items.IRON_INGOT, 6, Items.GOLD_INGOT, 2, ModItems.SHUTTER_UNIT, 2,
				ModItems.IMAGE_SENSOR, 2, Items.LEATHER, 2, Items.DIAMOND, 1);
		add(Category.BODY, ModItems.CAMERA_BODY_CINE, 1, Items.IRON_INGOT, 12, Items.COPPER_INGOT, 4, ModItems.SHUTTER_UNIT, 1,
				ModItems.IMAGE_SENSOR, 2, Items.DIAMOND, 2, Items.REDSTONE, 6, Items.COAL, 3);
		// --- 1.7.0 부품 ---------------------------------------------------------------------------
		add(Category.LENS, ModItems.LENS_24_70, 1, ModItems.LENS_ELEMENT, 5, ModItems.LENS_HELICOID, 2, ModItems.APERTURE_BLADE, 3,
				Items.IRON_INGOT, 4, Items.GOLD_INGOT, 1, Items.COAL, 2);
		add(Category.LENS, ModItems.LENS_135, 1, ModItems.LENS_ELEMENT, 5, ModItems.LENS_HELICOID, 1, ModItems.APERTURE_BLADE, 4,
				Items.IRON_INGOT, 4, Items.DIAMOND, 1, Items.COAL, 2);
		add(Category.LENS, ModItems.LENS_TILT_SHIFT, 1, ModItems.LENS_ELEMENT, 4, ModItems.LENS_HELICOID, 2, ModItems.APERTURE_BLADE, 2,
				Items.IRON_INGOT, 5, Items.REDSTONE, 2);
		add(Category.LENS, ModItems.LENS_ANAMORPHIC, 1, ModItems.LENS_ELEMENT, 4, ModItems.LENS_HELICOID, 1, ModItems.APERTURE_BLADE, 2,
				Items.IRON_INGOT, 4, Items.LAPIS_LAZULI, 4, Items.AMETHYST_SHARD, 2);
		add(Category.LENS, ModItems.LENS_HELIOS, 1, ModItems.LENS_ELEMENT, 2, ModItems.LENS_HELICOID, 1, ModItems.APERTURE_BLADE, 2,
				Items.IRON_INGOT, 2, Items.COPPER_INGOT, 1);
		add(Category.FLASH, ModItems.FLASH_SOFTBOX, 1, ModItems.FLASH_SPEEDLITE, 1, Items.WHITE_WOOL, 2, Items.STICK, 2);
		add(Category.FLASH, ModItems.MIC_SHOTGUN, 1, Items.IRON_INGOT, 2, Items.COPPER_INGOT, 2, Items.REDSTONE, 2, Items.GRAY_WOOL, 1);
		add(Category.GRIP, ModItems.GRIP_GIMBAL, 1, Items.IRON_INGOT, 6, Items.REDSTONE, 6, Items.COPPER_INGOT, 4, Items.GOLD_INGOT, 1);
		add(Category.GRIP, ModItems.GRIP_WOOD, 1, Items.DARK_OAK_PLANKS, 3, Items.IRON_INGOT, 1);
		add(Category.FINDER, ModItems.MONITOR_7IN, 1, ModItems.MONITOR_FIELD, 1, Items.GLASS_PANE, 2, Items.IRON_INGOT, 2, Items.REDSTONE, 2);
		add(Category.FILTER, ModItems.FILTER_MIST, 1, ModItems.OPTICAL_GLASS_BLANK, 1, Items.IRON_NUGGET, 4, Items.BONE_MEAL, 1);
		add(Category.FILTER, ModItems.FILTER_VND, 1, ModItems.OPTICAL_GLASS_BLANK, 2, Items.IRON_NUGGET, 6, Items.COAL, 2);
		add(Category.FILTER, ModItems.FILTER_RED, 1, ModItems.OPTICAL_GLASS_BLANK, 1, Items.IRON_NUGGET, 4, Items.RED_DYE, 2);
		// --- SD 카드 · 앨범 · 노트북 -------------------------------------------------------------
		add(Category.PARTS, ModItems.SD_CARD_16, 1, Items.COPPER_INGOT, 1, Items.REDSTONE, 2, Items.GOLD_NUGGET, 2);
		add(Category.PARTS, ModItems.SD_CARD_64, 1, Items.COPPER_INGOT, 1, Items.REDSTONE, 4, Items.GOLD_INGOT, 1, Items.LAPIS_LAZULI, 2);
		add(Category.PARTS, ModItems.SD_CARD_256, 1, Items.COPPER_INGOT, 2, Items.REDSTONE, 8, Items.GOLD_INGOT, 2, Items.DIAMOND, 1);
		add(Category.PARTS, ModItems.PHOTO_ALBUM, 1, Items.LEATHER, 2, Items.PAPER, 8, Items.STRING, 1);
		add(Category.PARTS, ModItems.CAMERA_BAG, 1, Items.LEATHER, 6, Items.GRAY_WOOL, 3, Items.STRING, 4, Items.IRON_NUGGET, 4);
		add(Category.PARTS, com.shutter_rig.ModBlocks.PHOTO_LAPTOP_ITEM, 1, Items.IRON_INGOT, 4, Items.GLASS_PANE, 2, Items.REDSTONE, 6,
				Items.COPPER_INGOT, 2, Items.QUARTZ, 2, Items.GLOWSTONE_DUST, 2);
		// --- 렌즈 -----------------------------------------------------------------------------
		add(Category.LENS, ModItems.LENS_SIGMA_18_50, 1, ModItems.LENS_ELEMENT, 2, ModItems.LENS_HELICOID, 1,
				ModItems.APERTURE_BLADE, 2, Items.IRON_INGOT, 2, Items.COAL, 1);
		add(Category.LENS, ModItems.LENS_WIDE, 1, ModItems.LENS_ELEMENT, 3, ModItems.LENS_HELICOID, 1,
				ModItems.APERTURE_BLADE, 2, Items.IRON_INGOT, 3, Items.COAL, 1);
		add(Category.LENS, ModItems.LENS_TELEPHOTO, 1, ModItems.LENS_ELEMENT, 4, ModItems.LENS_HELICOID, 2,
				ModItems.APERTURE_BLADE, 2, Items.IRON_INGOT, 4, Items.AMETHYST_SHARD, 2, Items.COAL, 2);
		add(Category.LENS, ModItems.LENS_MACRO, 1, ModItems.LENS_ELEMENT, 2, ModItems.LENS_HELICOID, 1,
				ModItems.APERTURE_BLADE, 2, Items.QUARTZ, 4, Items.IRON_INGOT, 1);
		// --- 플래시 ---------------------------------------------------------------------------
		add(Category.FLASH, ModItems.FLASH_SPEEDLITE, 1, Items.GLOWSTONE_DUST, 4, Items.REDSTONE, 4, Items.GOLD_INGOT, 1,
				Items.COPPER_INGOT, 2, Items.IRON_INGOT, 2, Items.GLASS, 1, Items.COAL, 1);
		add(Category.FLASH, ModItems.FLASH_MINI, 1, Items.GLOWSTONE_DUST, 2, Items.REDSTONE, 2, Items.COPPER_INGOT, 1,
				Items.IRON_INGOT, 1, Items.GLASS, 1);
		// --- 그립 -----------------------------------------------------------------------------
		add(Category.GRIP, ModItems.GRIP_SHOOTING, 1, Items.IRON_INGOT, 3, Items.COPPER_INGOT, 2, Items.REDSTONE, 1,
				Items.LEATHER, 2);
		add(Category.GRIP, ModItems.GRIP_CAGE, 1, Items.IRON_INGOT, 8, Items.COAL, 2);
		add(Category.GRIP, ModItems.GRIP_CAGE_FULL, 1, Items.IRON_INGOT, 12, Items.COPPER_INGOT, 2, Items.COAL, 2, Items.RED_DYE, 1);
		// --- 파인더 ---------------------------------------------------------------------------
		add(Category.FINDER, ModItems.FINDER_LOUPE, 1, ModItems.LENS_ELEMENT, 1, Items.IRON_INGOT, 3, Items.COAL, 2,
				Items.LEATHER, 1);
		add(Category.FINDER, ModItems.FINDER_EYECUP, 1, Items.LEATHER, 3, Items.COAL, 1);
		// --- 1.4.0 추가 -------------------------------------------------------------------------
		add(Category.LENS, ModItems.LENS_PANCAKE, 1, ModItems.LENS_ELEMENT, 1, ModItems.APERTURE_BLADE, 2, Items.IRON_INGOT, 1, Items.COAL, 1);
		add(Category.LENS, ModItems.LENS_PORTRAIT, 1, ModItems.LENS_ELEMENT, 3, ModItems.LENS_HELICOID, 1, ModItems.APERTURE_BLADE, 4,
				Items.GOLD_INGOT, 1, Items.IRON_INGOT, 2, Items.COAL, 1);
		add(Category.LENS, ModItems.LENS_FISHEYE, 1, ModItems.LENS_ELEMENT, 3, ModItems.LENS_HELICOID, 1, ModItems.APERTURE_BLADE, 2,
				Items.AMETHYST_SHARD, 2, Items.IRON_INGOT, 2, Items.COAL, 1);
		add(Category.LENS, ModItems.LENS_SUPERZOOM, 1, ModItems.LENS_ELEMENT, 5, ModItems.LENS_HELICOID, 3, ModItems.APERTURE_BLADE, 2,
				Items.IRON_INGOT, 6, Items.QUARTZ, 4, Items.DIAMOND, 1);
		add(Category.FLASH, ModItems.FLASH_LED, 1, Items.GLOWSTONE_DUST, 6, Items.REDSTONE, 2, Items.COPPER_INGOT, 2, Items.IRON_INGOT, 1,
				Items.QUARTZ, 1);
		add(Category.FLASH, ModItems.FLASH_TRIGGER, 1, Items.REDSTONE, 3, Items.COPPER_INGOT, 1, Items.IRON_INGOT, 1,
				Items.GOLD_NUGGET, 2, Items.AMETHYST_SHARD, 1);
		add(Category.GRIP, ModItems.GRIP_BATTERY, 1, Items.IRON_INGOT, 4, Items.COPPER_INGOT, 2, Items.REDSTONE, 2, Items.GOLD_INGOT, 1,
				Items.COAL, 1);
		add(Category.GRIP, ModItems.GRIP_L_BRACKET, 1, Items.IRON_INGOT, 3, Items.COAL, 1);
		add(Category.FINDER, ModItems.FINDER_ANGLE, 1, ModItems.LENS_ELEMENT, 1, Items.QUARTZ, 1, Items.IRON_INGOT, 2, Items.COPPER_INGOT, 1,
				Items.LEATHER, 1);
		add(Category.FINDER, ModItems.FINDER_HOOD, 1, Items.LEATHER, 2, Items.IRON_INGOT, 1, Items.COAL, 2);
		add(Category.FINDER, ModItems.MONITOR_FIELD, 1, ModItems.IMAGE_SENSOR, 1, Items.GLASS_PANE, 2, Items.COPPER_INGOT, 4,
				Items.REDSTONE, 4, Items.GLOWSTONE_DUST, 2, Items.IRON_INGOT, 3, Items.COAL, 2, Items.RED_DYE, 1);
		add(Category.FILTER, ModItems.FILTER_ND, 1, ModItems.OPTICAL_GLASS_BLANK, 1, Items.COAL, 2, Items.IRON_INGOT, 1);
		add(Category.FILTER, ModItems.FILTER_CPL, 1, ModItems.OPTICAL_GLASS_BLANK, 1, Items.AMETHYST_SHARD, 1, Items.LAPIS_LAZULI, 1,
				Items.IRON_INGOT, 1);
		add(Category.FILTER, ModItems.FILTER_STAR, 1, ModItems.OPTICAL_GLASS_BLANK, 1, Items.QUARTZ, 1, Items.GLOWSTONE_DUST, 1,
				Items.IRON_INGOT, 1);
		add(Category.FILTER, ModItems.FILTER_IR, 1, ModItems.OPTICAL_GLASS_BLANK, 1, Items.REDSTONE, 2, Items.COAL, 1, Items.IRON_INGOT, 1);
		all = Collections.unmodifiableList(new ArrayList<>(BY_ID.values()));
	}

	public static List<Recipe> all() {
		ensure();
		return all;
	}

	public static List<Recipe> of(Category category) {
		List<Recipe> out = new ArrayList<>();
		for (Recipe r : all()) {
			if (r.category() == category) {
				out.add(r);
			}
		}
		return out;
	}

	public static Recipe byId(String id) {
		ensure();
		return BY_ID.get(id);
	}

	// ------------------------------------------------------------------------------------------
	// 인벤토리 계산 (메인 36칸 + 왼손)

	public static int count(PlayerInventory inv, Item item) {
		int n = 0;
		for (int i = 0; i < PlayerInventory.MAIN_SIZE; i++) {
			ItemStack s = inv.getStack(i);
			if (s.isOf(item)) {
				n += s.getCount();
			}
		}
		ItemStack off = inv.getStack(PlayerInventory.OFF_HAND_SLOT);
		return off.isOf(item) ? n + off.getCount() : n;
	}

	public static boolean canCraft(PlayerEntity player, Recipe r) {
		if (player.getAbilities().creativeMode) {
			return true;
		}
		for (Ingredient ing : r.ingredients()) {
			if (count(player.getInventory(), ing.item()) < ing.count()) {
				return false;
			}
		}
		return true;
	}

	private static void consume(PlayerInventory inv, Item item, int amount) {
		int left = amount;
		for (int i = 0; i < PlayerInventory.MAIN_SIZE && left > 0; i++) {
			left -= take(inv, i, item, left);
		}
		if (left > 0) {
			take(inv, PlayerInventory.OFF_HAND_SLOT, item, left);
		}
	}

	private static int take(PlayerInventory inv, int slot, Item item, int max) {
		ItemStack s = inv.getStack(slot);
		if (!s.isOf(item)) {
			return 0;
		}
		int n = Math.min(max, s.getCount());
		s.decrement(n);
		return n;
	}

	/**
	 * 서버: 작업대 화면이 열려 있고 재료가 충분하면 times 번 제작. 크리에이티브는 재료 없이 제작.
	 * @return 실제로 만든 횟수
	 */
	public static int craft(ServerPlayerEntity player, String id, int times) {
		Recipe r = byId(id);
		if (r == null || !(player.currentScreenHandler instanceof WorkbenchScreenHandler h) || !h.canUse(player)) {
			return 0;
		}
		int made = 0;
		for (int t = 0; t < Math.max(1, Math.min(times, 16)); t++) {
			if (!canCraft(player, r)) {
				break;
			}
			if (!player.getAbilities().creativeMode) {
				for (Ingredient ing : r.ingredients()) {
					consume(player.getInventory(), ing.item(), ing.count());
				}
			}
			player.getInventory().offerOrDrop(r.resultStack());
			made++;
		}
		// 작업대 화면에는 인벤토리 칸이 없어서, 열려 있는 동안 서버의 인벤토리 변화가 클라이언트에 안 감
		// → 재료가 줄지 않은 것처럼 보이고 계속 만들어지는 것처럼 보였음. 플레이어 인벤토리를 직접 동기화.
		player.playerScreenHandler.sendContentUpdates();
		if (made > 0) {
			player.getInventory().markDirty();
			player.getWorld().playSound(null, player.getX(), player.getY(), player.getZ(), ModSounds.ATTACHMENT_SNAP,
					SoundCategory.BLOCKS, 0.8f, 0.9f + player.getRandom().nextFloat() * 0.2f);
		}
		return made;
	}
}
