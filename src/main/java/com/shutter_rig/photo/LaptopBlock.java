package com.shutter_rig.photo;

import org.jetbrains.annotations.Nullable;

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
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;

/** 사진 작업 노트북: SD 카드를 꽂아 사진을 보고 앨범으로 옮기거나 인화합니다. */
public class LaptopBlock extends HorizontalFacingBlock {
	private static final VoxelShape BASE = Block.createCuboidShape(1, 0, 2, 15, 1.2, 13);
	private static final VoxelShape NORTH = VoxelShapes.union(BASE, Block.createCuboidShape(1, 0, 12, 15, 10, 14));
	private static final VoxelShape SOUTH = VoxelShapes.union(BASE, Block.createCuboidShape(1, 0, 2, 15, 10, 4));
	private static final VoxelShape EAST = VoxelShapes.union(Block.createCuboidShape(3, 0, 1, 14, 1.2, 15), Block.createCuboidShape(2, 0, 1, 4, 10, 15));
	private static final VoxelShape WEST = VoxelShapes.union(Block.createCuboidShape(2, 0, 1, 13, 1.2, 15), Block.createCuboidShape(12, 0, 1, 14, 10, 15));

	public LaptopBlock(Settings settings) {
		super(settings);
		this.setDefaultState(this.stateManager.getDefaultState().with(FACING, net.minecraft.util.math.Direction.NORTH));
	}

	@Override
	protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
		builder.add(FACING);
	}

	@Nullable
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
		return new SimpleNamedScreenHandlerFactory((syncId, inv, player) ->
				new LaptopScreenHandler(syncId, inv, ScreenHandlerContext.create(world, pos)), Text.translatable("container.shutter_rig.laptop"));
	}
}
