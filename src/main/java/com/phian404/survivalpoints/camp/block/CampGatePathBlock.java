package com.phian404.survivalpoints.camp.block;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DirtPathBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Тропинка под створкой калитки лагеря.
 *
 * <p>Ванильный {@link DirtPathBlock} держится только под воздухом или
 * {@code FenceGateBlock}: его {@code canSurvive} возвращает false, когда сверху
 * дверь. Через {@code updateShape} это планирует тик, а {@code tick} вызывает
 * {@code FarmBlock.turnToDirt} — тропинка под калиткой за один тик становится
 * обычной землёй. Восстановление на этапе генерации не помогает: decay живёт
 * в самом блоке и срабатывает снова при первом же обновлении соседей.
 *
 * <p>Этот блок — тот же {@code dirt_path} по внешнему виду и форме, но он
 * разрешает стоять над собой {@link CampGateBlock} (а значит и
 * {@link MeshGateBlock}) и клетке откатной створки {@link CampGateLeafBlock},
 * а также не деградирует под ними. Для всех остальных блоков сверху ванильное
 * поведение сохраняется: поставить что-то твёрдое на тропинку по-прежнему
 * превращает её в землю.
 */
public class CampGatePathBlock extends DirtPathBlock {

    public CampGatePathBlock() {
        // Те же характеристики, что у ванильной тропинки: звук, твёрдость,
        // форма и карта цвета. Меняется только реакция на соседа сверху.
        super(BlockBehaviour.Properties.copy(Blocks.DIRT_PATH));
    }

    /**
     * Тропинка держит калитку или створку откатных ворот. Остальные случаи —
     * как у ванильного блока.
     */
    @Override
    public boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        if (holdsGate(level.getBlockState(pos.above()))) {
            return true;
        }
        return super.canSurvive(state, level, pos);
    }

    /**
     * Страховка от тика, запланированного до постановки створки: если калитка
     * или створка уже стоит, тропинку не трогаем. Без них — обычный ванильный
     * decay.
     */
    @Override
    public void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (holdsGate(level.getBlockState(pos.above()))) {
            return;
        }
        super.tick(state, level, pos, random);
    }

    private static boolean holdsGate(BlockState above) {
        return above.getBlock() instanceof CampGateBlock
                || above.getBlock() instanceof CampGateLeafBlock;
    }
}
