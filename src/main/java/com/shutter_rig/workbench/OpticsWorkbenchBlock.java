package com.shutter_rig.workbench;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.HorizontalFacingBlock;
import net.minecraft.block.ShapeContext;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.screen.NamedScreenHandlerFactory;
import net.minecraft.screen.ScreenHandlerContext;
import net.minecraft.screen.SimpleNamedScreenHandlerFactory;
import net.minecraft.state.StateManager;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;

/**
 * 광학 작업대. 우클릭하면 제작 화면이 열리고, 재료는 플레이어 인벤토리에서 바로 씁니다 (블록 안에 보관 없음).
 * 앞면(서랍)이 설치한 사람 쪽을 봅니다.
 */
public class OpticsWorkbenchBlock extends HorizontalFacingBlock {
	private static final Text TITLE = Text.translatable("container.shutter_rig.optics_workbench");
	private static final VoxelShape BASE = Block.createCuboidShape(0, 0, 0, 16, 12.6, 16);
	private static final VoxelShape NORTH = VoxelShapes.union(BASE, Block.createCuboidShape(0, 12.6, 14.4, 16, 16, 15.6));
	private static final VoxelShape SOUTH = VoxelShapes.union(BASE, Block.createCuboidShape(0, 12.6, 0.4, 16, 16, 1.6));
	private static final VoxelShape EAST = VoxelShapes.union(BASE, Block.createCuboidShape(0.4, 12.6, 0, 1.6, 16, 16));
	private static final VoxelShape WEST = VoxelShapes.union(BASE, Block.createCuboidShape(14.4, 12.6, 0, 15.6, 16, 16));

	public OpticsWorkbenchBlock(Settings settings) {
		super(settings);
		this.setDefaultState(this.stateManager.getDefaultState().with(FACING, Direction.NORTH));
	}

	@Override
	protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
		builder.add(FACING);
	}

	@Override
	public BlockState getPlacementState(ItemPlacementContext ctx) {
		return this.getDefaultState().with(FACING, ctx.getHorizontalPlayerFacing().getOpposite());
	}

	@Override
	public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
		return switch (state.get(FACING)) {
			case SOUTH -> SOUTH;
			case EAST -> EAST;
			case WEST -> WEST;
			default -> NORTH;
		};
	}

	@Override
	public ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player, Hand hand, BlockHitResult hit) {
		if (!world.isClient) {
			player.openHandledScreen(state.createScreenHandlerFactory(world, pos));
		}
		return ActionResult.success(world.isClient);
	}

	@Override
	public NamedScreenHandlerFactory createScreenHandlerFactory(BlockState state, World world, BlockPos pos) {
		return new SimpleNamedScreenHandlerFactory((syncId, inventory, player) ->
				new WorkbenchScreenHandler(syncId, inventory, ScreenHandlerContext.create(world, pos)), TITLE);
	}
}
