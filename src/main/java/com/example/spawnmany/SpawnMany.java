package com.example.spawnmany;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

public class SpawnMany implements ModInitializer {
    private static final int PER_TICK = 20; // spread out so the game doesn't freeze
    private static final List<Job> JOBS = new ArrayList<>();

    private static final class Job {
        ServerLevel level;
        BlockPos pos;
        EntityType<?> type;
        int left;
    }

    @Override
    public void onInitialize() {
        CommandRegistrationCallback.EVENT.register((dispatcher, access, env) -> dispatcher.register(
            literal("spawn")
                .requires(source -> source.hasPermission(2))
                .then(literal("stop").executes(ctx -> {
                    JOBS.clear();
                    ctx.getSource().sendSuccess(() -> Component.literal("Spawning stopped."), false);
                    return 1;
                }))
                .then(literal("item")
                    .then(argument("id", ResourceLocationArgument.id())
                        .suggests((ctx, builder) -> SharedSuggestionProvider.suggestResource(
                            BuiltInRegistries.ITEM.keySet(), builder))
                        .then(argument("count", IntegerArgumentType.integer(1, 10000))
                            .executes(ctx -> run(ctx, true)))))
                .then(argument("id", ResourceLocationArgument.id())
                    .suggests((ctx, builder) -> SharedSuggestionProvider.suggestResource(
                        Stream.concat(BuiltInRegistries.ENTITY_TYPE.keySet().stream(),
                            BuiltInRegistries.ITEM.keySet().stream()), builder))
                    .then(argument("count", IntegerArgumentType.integer(1, 10000))
                        .executes(ctx -> run(ctx, false))))
        ));

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (JOBS.isEmpty()) return;
            Job job = JOBS.get(0);
            for (int i = 0; i < PER_TICK && job.left > 0; i++, job.left--) {
                BlockPos pos = job.pos.offset(job.level.random.nextInt(17) - 8, 0, job.level.random.nextInt(17) - 8);
                job.type.spawn(job.level, pos, EntitySpawnReason.COMMAND);
            }
            if (job.left <= 0) JOBS.remove(0);
        });

        ServerLifecycleEvents.SERVER_STOPPED.register(server -> JOBS.clear());
    }

    private static int run(CommandContext<CommandSourceStack> ctx, boolean itemOnly) {
        ResourceLocation id = ResourceLocationArgument.getId(ctx, "id");
        int count = IntegerArgumentType.getInteger(ctx, "count");
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        BlockPos pos = BlockPos.containing(source.getPosition());

        if (!itemOnly && BuiltInRegistries.ENTITY_TYPE.containsKey(id)
                && BuiltInRegistries.ENTITY_TYPE.getValue(id).canSummon()) {
            Job job = new Job();
            job.level = level;
            job.pos = pos;
            job.type = BuiltInRegistries.ENTITY_TYPE.getValue(id);
            job.left = count;
            JOBS.add(job);
        } else if (BuiltInRegistries.ITEM.containsKey(id)) {
            Item item = BuiltInRegistries.ITEM.getValue(id);
            for (int left = count; left > 0; ) {
                int size = Math.min(left, item.getDefaultMaxStackSize());
                level.addFreshEntity(new ItemEntity(level, pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5,
                    new ItemStack(item, size)));
                left -= size;
            }
        } else {
            source.sendFailure(Component.literal("No mob or item called " + id));
            return 0;
        }
        source.sendSuccess(() -> Component.literal("Spawning " + count + " x " + id.getPath()), true);
        return 1;
    }
}
