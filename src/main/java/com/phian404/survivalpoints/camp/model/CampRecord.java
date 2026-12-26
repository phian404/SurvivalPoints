package com.phian404.survivalpoints.camp.model;

import com.phian404.survivalpoints.camp.CampTuning;
import com.phian404.survivalpoints.camp.leader.Delivery;
import com.phian404.survivalpoints.camp.layout.CampBorder;
import com.phian404.survivalpoints.camp.layout.CampShape;
import com.phian404.survivalpoints.entity.BaseSurvivorEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Данные одного лагеря.
 *
 * <p>Лагерь — общность мира, а не собственность игрока: у мировых лагерей
 * {@code owner == null}. Единственный «якорь» лагеря — радио вышка
 * ({@link #getAnchor()}): пока она стоит, лагерь существует.
 *
 * <p>Класс хранит только данные: блоки лагеря живут в мире, а связи «страж ↔ пост»
 * и «лагерь ↔ лагерь» — здесь.
 *
 * <p><b>Контракт коллекций.</b> Все геттеры ({@link #getPosts()}, {@link #getPois()},
 * {@link #getResidents()}, {@link #getGuardianPosts()}, {@link #getModuleSlots()},
 * {@link #getRelations()}) отдают неизменяемое представление: добавить или удалить
 * элемент через них нельзя, менять состав — только методами этого класса.
 * Представление живое (не копия), поэтому оно сразу отражает последующие изменения;
 * итерация по нему во время мутации лагеря даст
 * {@code ConcurrentModificationException} — такие циклы копируют список себе.
 * Элементы ({@link CampPost}, {@link CampModuleSlot}) при этом мутабельны, поэтому
 * «неизменяемая коллекция» не означает «неизменяемое состояние».
 */
public class CampRecord {

    private final UUID id;
    private String name;
    private BlockPos center;
    private int radius;

    /** Владелец лагеря; {@code null} — лагерь общий для мира. */
    @Nullable
    private UUID owner;

    /**
     * Форма двора в мировых координатах: клетки {@code 0..2*radius} от центра.
     *
     * <p>Забор обводит застройку, поэтому двор — не всегда квадрат. Записи
     * старого формата тега не имеют, для них двор считается квадратом
     * {@code 2*radius+1}.
     */
    @Nullable
    private CampShape courtyard;

    /** Двор вместе с полосой территории за забором; {@code null}, если двора нет. */
    @Nullable
    private CampShape territory;

    /** Якорь лагеря — радио вышка. Пока стоит, лагерь существует. */
    private BlockPos anchor;

    /**
     * Позиция створки ворот (нижняя половина). {@code null} — ворот ещё нет.
     *
     * <p>Створка одна, ровно в центре южной стены: две двери в соседних
     * клетках проёма распахивались вразнобой и визуально не читались как
     * ворота. Соседние клетки пролёта заняты глухими панелями, они и дают
     * двери раму.
     */
    @Nullable
    private BlockPos gatePos;

    private final List<CampPost> posts = new ArrayList<>();

    /**
     * Слоты модулей лагеря: slotId → слот.
     *
     * <p>Ключ — строковый id, а не UUID: слоты адресуются по смыслу
     * ({@code farm_nw}), чтобы планировка читалась в NBT и в командах.
     */
    private final Map<String, CampModuleSlot> moduleSlots = new LinkedHashMap<>();

    /** Точки интереса лагеря. Каждая привязана к слоту через {@link CampPoi#getSlotId()}. */
    private final List<CampPoi> pois = new ArrayList<>();

    /** Привязка стража к посту: id стража → id поста. */
    private final Map<UUID, UUID> guardianPosts = new HashMap<>();

    /**
     * Постоянные identity UUID жителей лагеря.
     *
     * <p>Источник истины о составе лагеря: сущности в мире могут быть не
     * загружены, а запись переживает выгрузку чанков и перезапуск.
     */
    private final List<UUID> residents = new ArrayList<>();

    /** Лидер лагеря по постоянному identity UUID; {@code null} — лидера нет. */
    @Nullable
    private UUID leaderIdentityId;
    private final Map<UUID, Delivery> deliveries = new HashMap<>();

    public Delivery delivery(UUID player, long day) {
        return Delivery.current(deliveries.get(player), id, player, day, food + bread < getResidents().size());
    }

    public void setDelivery(UUID player, Delivery delivery) {
        deliveries.put(player, delivery);
    }

    /**
     * Признак того, что население лагеря уже создано.
     *
     * <p>Защита от повторного спавна. Старые лагеря без тега загружаются как
     * {@code false}, но автоматического создания при загрузке нет.
     */
    private boolean populationInitialized = false;

    /** Был ли в лагере хотя бы один успешно созданный житель. */
    private boolean hadResidents = false;

    /** Отношения с другими лагерями: id лагеря → отношение. */
    private final Map<UUID, CampRelation> relations = new HashMap<>();

    // --- Ресурсы лагеря ---
    private int food = 0;
    private int bread = 0;
    private int ammo = 0;
    private int weapons = 0;
    private int materials = 0;

    // --- Режим ---
    private boolean night = false;
    /** Ручной флаг «лагерь закрыт» (глава или игрок закрыл лагерь днём). */
    private boolean closed = false;
    private int alertRadius = CampTuning.CAMP_ALERT_RADIUS_DAY;

    // --- Таймеры ---
    private int staffCheckTimer = 0;
    private int radioCallTimer = 0;

    public CampRecord(String name, BlockPos anchor, int radius, @Nullable UUID owner) {
        this(UUID.randomUUID(), name, anchor, radius, owner);
    }

    private CampRecord(UUID id, String name, BlockPos anchor, int radius, @Nullable UUID owner) {
        this.id = id;
        this.name = name;
        this.anchor = anchor;
        this.center = anchor;
        this.radius = radius;
        this.owner = owner;
    }

    // ==================== Идентификация ====================

    public UUID getId() {
        return this.id;
    }

    /** Короткое имя лагеря для команд и чата (первые 8 символов id). */
    public String getShortId() {
        return this.id.toString().substring(0, 8);
    }

    public String getName() {
        return this.name;
    }

    public void setName(String name) {
        this.name = name;
    }

    @Nullable
    public UUID getOwner() {
        return this.owner;
    }

    public void setOwner(@Nullable UUID owner) {
        this.owner = owner;
    }

    /** Личный ли это лагерь (принадлежит игроку). */
    public boolean isPersonal() {
        return this.owner != null;
    }

    // ==================== Геометрия ====================

    public BlockPos getCenter() {
        return this.center;
    }

    public void setCenter(BlockPos center) {
        this.center = center;
    }

    public int getRadius() {
        return this.radius;
    }

    public void setRadius(int radius) {
        this.radius = radius;
    }

    public BlockPos getAnchor() {
        return this.anchor;
    }

    public void setAnchor(BlockPos anchor) {
        this.anchor = anchor;
    }

    @Nullable
    public BlockPos getGatePos() {
        return this.gatePos;
    }

    public void setGatePos(BlockPos gatePos) {
        this.gatePos = gatePos;
    }

    /** Содержит ли лагерь точку (с запасом на радиус тревоги). */
    public boolean contains(BlockPos pos) {
        double dx = pos.getX() - this.center.getX();
        double dz = pos.getZ() - this.center.getZ();
        double r = this.radius + this.alertRadius;
        return dx * dx + dz * dz <= r * r;
    }

    /**
     * Лежит ли точка на территории лагеря — во дворе или в полосе за забором.
     *
     * <p>Территория шире двора на {@link CampTuning#CAMP_TERRITORY_MARGIN} клеток
     * и задаёт бой стража: за её пределами монстров он не берёт в цель.
     */
    public boolean isInsideTerritory(BlockPos pos) {
        if (this.territory != null) {
            return this.territory.contains(localX(pos), localZ(pos));
        }
        return CampBorder.territory(pos.getX() - this.center.getX(),
                pos.getZ() - this.center.getZ(), this.radius,
                CampTuning.CAMP_TERRITORY_MARGIN);
    }

    /**
     * Задать форму двора; {@code null} возвращает квадратный двор.
     *
     * <p>Форма приходит в мировых координатах: клетка {@code (x, z)} — это
     * смещение {@code x - radius, z - radius} от центра, как у
     * {@code CampSitePlanner.Plan#localToWorld}.
     */
    public void setCourtyard(@Nullable CampShape shape) {
        this.courtyard = shape;
        this.territory = shape == null ? null : shape.withGap(CampTuning.CAMP_TERRITORY_MARGIN);
    }

    /** Форма двора; {@code null} — лагерь старого формата с квадратным двором. */
    @Nullable
    public CampShape getCourtyard() {
        return this.courtyard;
    }

    /** Лежит ли точка внутри забора. */
    public boolean isInsideCourtyard(BlockPos pos) {
        if (this.courtyard != null) {
            return this.courtyard.contains(localX(pos), localZ(pos));
        }
        return CampBorder.inside(pos.getX() - this.center.getX(),
                pos.getZ() - this.center.getZ(), this.radius, 0);
    }

    /** Клетка формы по оси X для мировой точки. */
    private int localX(BlockPos pos) {
        return pos.getX() - this.center.getX() + this.radius;
    }

    /** Клетка формы по оси Z для мировой точки. */
    private int localZ(BlockPos pos) {
        return pos.getZ() - this.center.getZ() + this.radius;
    }

    /** Расстояние от центра лагеря по горизонтали. */
    public double distanceToCenter(BlockPos pos) {
        double dx = pos.getX() - this.center.getX();
        double dz = pos.getZ() - this.center.getZ();
        return Math.sqrt(dx * dx + dz * dz);
    }

    // ==================== Посты ====================

    /** Посты лагеря (только чтение; менять через {@link #addPost}/{@link #removePost}). */
    public List<CampPost> getPosts() {
        return Collections.unmodifiableList(this.posts);
    }

    public void addPost(CampPost post) {
        this.posts.add(post);
    }

    public void removePost(CampPost post) {
        this.posts.remove(post);
        this.guardianPosts.values().removeIf(id -> id.equals(post.getId()));
    }

    /** Найти пост по id. */
    @Nullable
    public CampPost getPost(UUID postId) {
        for (CampPost post : this.posts) {
            if (post.getId().equals(postId)) {
                return post;
            }
        }
        return null;
    }

    /** Свободный пост (если есть). */
    @Nullable
    public CampPost getFreePost() {
        for (CampPost post : this.posts) {
            if (post.isFree()) {
                return post;
            }
        }
        return null;
    }

    // ==================== Слоты модулей ====================

    /** Слоты модулей лагеря (только чтение; менять через {@link #setModuleSlot}). */
    public Map<String, CampModuleSlot> getModuleSlots() {
        return Collections.unmodifiableMap(this.moduleSlots);
    }

    /** Слот по id (или {@code null}). */
    @Nullable
    public CampModuleSlot getModuleSlot(String slotId) {
        return this.moduleSlots.get(slotId);
    }

    /**
     * Записать слот. Существующий слот того же id заменяется целиком: слот
     * описывает одно размещение, и «наложение» двух наборов полей здесь
     * всегда ошибка вызывающего.
     *
     * @param slot слот
     * @return прежний слот с этим id (или {@code null})
     */
    @Nullable
    public CampModuleSlot setModuleSlot(CampModuleSlot slot) {
        return this.moduleSlots.put(slot.getSlotId(), slot);
    }

    /** Убрать слот по id (или {@code null}, если такого не было). */
    @Nullable
    public CampModuleSlot removeModuleSlot(String slotId) {
        return this.moduleSlots.remove(slotId);
    }

    /** Сколько слотов занято. */
    public int getModuleSlotCount() {
        return this.moduleSlots.size();
    }

    // ==================== Точки интереса ====================

    /** Все POI лагеря (только чтение; менять через {@link #replacePois}). */
    public List<CampPoi> getPois() {
        return Collections.unmodifiableList(this.pois);
    }

    /**
     * POI указанного слота.
     *
     * @param slotId id слота
     * @return список точек (пустой, если у слота их нет)
     */
    public List<CampPoi> getPoisOf(String slotId) {
        List<CampPoi> result = new ArrayList<>();
        for (CampPoi poi : this.pois) {
            if (poi.getSlotId().equals(slotId)) {
                result.add(poi);
            }
        }
        return result;
    }

    /**
     * Заменить точки слота целиком.
     *
     * <p>Замена, а не добавление: при перегенерации слота старый набор POI
     * относится к прежней планировке. Если шаблон поменялся, часть точек
     * исчезла, и «докидывание» оставило бы висячие POI в воздухе.
     *
     * @param slotId id слота
     * @param newPois новый набор (может быть пустым — тогда точки снимаются)
     * @return сколько точек было снято
     */
    public int replacePois(String slotId, List<CampPoi> newPois) {
        int removed = 0;
        for (int i = this.pois.size() - 1; i >= 0; i--) {
            if (this.pois.get(i).getSlotId().equals(slotId)) {
                this.pois.remove(i);
                removed++;
            }
        }
        this.pois.addAll(newPois);
        return removed;
    }

    /** Сколько всего POI. */
    public int getPoiCount() {
        return this.pois.size();
    }

    // ==================== Штат ====================

    /** Привязка стражей к постам (только чтение; менять через {@link #assignGuardian}/{@link #releaseGuardian}). */
    public Map<UUID, UUID> getGuardianPosts() {
        return Collections.unmodifiableMap(this.guardianPosts);
    }

    /** Назначить стража на пост. */
    public void assignGuardian(UUID guardianId, CampPost post) {
        post.assign(guardianId);
        this.guardianPosts.put(guardianId, post.getId());
    }

    /** Освободить пост стража. */
    public void releaseGuardian(UUID guardianId) {
        UUID postId = this.guardianPosts.remove(guardianId);
        if (postId != null) {
            CampPost post = this.getPost(postId);
            if (post != null) {
                post.assign(null);
            }
        }
    }

    /** Пост, на котором стоит страж (или {@code null}). */
    @Nullable
    public CampPost getPostOf(UUID guardianId) {
        UUID postId = this.guardianPosts.get(guardianId);
        return postId == null ? null : this.getPost(postId);
    }

    /** Сколько стражей привязано к лагерю. */
    public int getGuardianCount() {
        return this.guardianPosts.size();
    }

    // ==================== Население ====================

    /** Постоянные identity UUID жителей (только чтение; менять через {@link #addResident}/{@link #removeResident}). */
    public List<UUID> getResidents() {
        return Collections.unmodifiableList(this.residents);
    }

    /** Добавить жителя, если его ещё нет в списке. */
    public void addResident(UUID identityId) {
        if (!this.residents.contains(identityId)) {
            this.residents.add(identityId);
            this.hadResidents = true;
        }
    }

    /**
     * Убрать жителя из списка и освободить его пост.
     *
     * <p>Освобождение идёт через {@link #releaseGuardian(UUID)}: иначе пост
     * оставался бы занятым мёртвым или ушедшим стражем.
     */
    public void removeResident(UUID identityId) {
        this.residents.remove(identityId);
        this.releaseGuardian(identityId);
    }

    @Nullable
    public UUID getLeaderIdentityId() {
        return this.leaderIdentityId;
    }

    public void setLeaderIdentityId(@Nullable UUID leaderIdentityId) {
        this.leaderIdentityId = leaderIdentityId;
    }

    /** Сбросить лидера, только если это указанный житель. */
    public void clearLeaderIf(UUID identityId) {
        if (identityId.equals(this.leaderIdentityId)) {
            this.leaderIdentityId = null;
        }
    }

    /**
     * Найти преемника лидера среди жителей лагеря.
     *
     * <p>Сначала одним проходом собираются загруженные живые NPC лагеря по
     * постоянному identity UUID, затем обходятся {@link #residents} в порядке
     * вставки — первый доступный кандидат становится преемником. Выбор
     * детерминирован: случайных критериев и характеристик пока нет.
     *
     * <p>Ограничение первой версии: NPC в невыгруженных чанках не видны через
     * {@link ServerLevel#getAllEntities()} и пропускаются.
     *
     * @return первый живой загруженный житель лагеря или {@code null}
     */
    @Nullable
    public BaseSurvivorEntity findSuccessor(ServerLevel level) {
        Map<UUID, BaseSurvivorEntity> loaded = new HashMap<>();
        for (Entity entity : level.getAllEntities()) {
            if (entity instanceof BaseSurvivorEntity npc
                    && this.id.equals(npc.getCampId())
                    && npc.isAlive() && !npc.isDeadOrDying()) {
                loaded.put(npc.getIdentityId(), npc);
            }
        }
        for (UUID identityId : this.residents) {
            BaseSurvivorEntity candidate = loaded.get(identityId);
            if (candidate != null) {
                return candidate;
            }
        }
        return null;
    }

    public boolean isPopulationInitialized() {
        return this.populationInitialized;
    }

    public void setPopulationInitialized(boolean populationInitialized) {
        this.populationInitialized = populationInitialized;
    }

    /** Был ли лагерь хотя бы однажды заселён успешно созданным NPC. */
    public boolean hasEverHadResidents() {
        return this.hadResidents;
    }

    // ==================== Ресурсы ====================

    public int getFood() {
        return this.food;
    }

    public int getBread() {
        return this.bread;
    }

    public int getAmmo() {
        return this.ammo;
    }

    public int getWeapons() {
        return this.weapons;
    }

    public int getMaterials() {
        return this.materials;
    }

    public void addFood(int amount) {
        this.food = Math.max(0, this.food + amount);
    }

    public void addBread(int amount) {
        this.bread = Math.max(0, this.bread + amount);
    }

    public void addAmmo(int amount) {
        this.ammo = Math.max(0, this.ammo + amount);
    }

    public void addWeapons(int amount) {
        this.weapons = Math.max(0, this.weapons + amount);
    }

    public void addMaterials(int amount) {
        this.materials = Math.max(0, this.materials + amount);
    }

    /** Забрать хлеб (для кормления стражей). */
    public boolean takeBread(int amount) {
        if (this.bread < amount) {
            return false;
        }
        this.bread -= amount;
        return true;
    }

    // ==================== Режим ====================

    public boolean isNight() {
        return this.night;
    }

    public void setNight(boolean night) {
        this.night = night;
    }

    public boolean isClosed() {
        return this.closed;
    }

    public void setClosed(boolean closed) {
        this.closed = closed;
    }

    public int getAlertRadius() {
        return this.alertRadius;
    }

    public void setAlertRadius(int alertRadius) {
        this.alertRadius = alertRadius;
    }

    // ==================== Таймеры ====================

    public int getStaffCheckTimer() {
        return this.staffCheckTimer;
    }

    public void setStaffCheckTimer(int timer) {
        this.staffCheckTimer = timer;
    }

    public int getRadioCallTimer() {
        return this.radioCallTimer;
    }

    public void setRadioCallTimer(int timer) {
        this.radioCallTimer = timer;
    }

    // ==================== Отношения ====================
    /**
     * Отношения с другими лагерями (только чтение; менять через
     * {@link #setRelation}).
     *
     * <p>Как и остальные коллекции лагеря, это неизменяемое представление
     * живого поля: оно отражает последующие изменения, но не даёт их вносить.
     * Сами значения {@link CampRelation} — перечисление, менять в них нечего.
     */
    public Map<UUID, CampRelation> getRelations() {
        return Collections.unmodifiableMap(this.relations);
    }

    public CampRelation getRelation(UUID campId) {
        return this.relations.getOrDefault(campId, CampRelation.NEUTRAL);
    }

    public void setRelation(UUID campId, CampRelation relation) {
        this.relations.put(campId, relation);
    }

    // ==================== Сохранение ====================

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("Id", this.id);
        tag.putString("Name", this.name);
        tag.putLong("Center", this.center.asLong());
        tag.putInt("Radius", this.radius);
        tag.putLong("Anchor", this.anchor.asLong());
        if (this.gatePos != null) {
            tag.putLong("GatePos", this.gatePos.asLong());
        }
        if (this.owner != null) {
            tag.putUUID("Owner", this.owner);
        }
        if (this.courtyard != null) {
            tag.putLongArray("Courtyard", this.courtyard.keys());
        }

        ListTag postList = new ListTag();
        for (CampPost post : this.posts) {
            postList.add(post.save());
        }
        tag.put("Posts", postList);

        ListTag slotList = new ListTag();
        for (CampModuleSlot slot : this.moduleSlots.values()) {
            slotList.add(slot.save());
        }
        tag.put("ModuleSlots", slotList);

        ListTag poiList = new ListTag();
        for (CampPoi poi : this.pois) {
            poiList.add(poi.save());
        }
        tag.put("Pois", poiList);

        ListTag guardianList = new ListTag();
        for (Map.Entry<UUID, UUID> entry : this.guardianPosts.entrySet()) {
            CompoundTag pair = new CompoundTag();
            pair.putUUID("Guard", entry.getKey());
            pair.putUUID("Post", entry.getValue());
            guardianList.add(pair);
        }
        tag.put("Guardians", guardianList);

        ListTag residentList = new ListTag();
        for (UUID identityId : this.residents) {
            CompoundTag entry = new CompoundTag();
            entry.putUUID("Resident", identityId);
            residentList.add(entry);
        }
        tag.put("Residents", residentList);
        if (this.leaderIdentityId != null) {
            tag.putUUID("Leader", this.leaderIdentityId);
        }
        tag.putBoolean("PopulationInitialized", this.populationInitialized);
        tag.putBoolean("HadResidents", this.hadResidents);

        ListTag relationList = new ListTag();
        for (Map.Entry<UUID, CampRelation> entry : this.relations.entrySet()) {
            CompoundTag pair = new CompoundTag();
            pair.putUUID("Camp", entry.getKey());
            pair.putString("Relation", entry.getValue().name());
            relationList.add(pair);
        }
        tag.put("Relations", relationList);

        ListTag jobs = new ListTag();
        deliveries.forEach((player, job) -> {
            CompoundTag entry = new CompoundTag();
            entry.putUUID("Player", player);
            entry.putLong("Day", job.day());
            entry.putBoolean("Bread", job.bread());
            entry.putString("Stage", job.stage().name());
            jobs.add(entry);
        });
        tag.put("Deliveries", jobs);
        tag.putInt("Food", this.food);
        tag.putInt("Bread", this.bread);
        tag.putInt("Ammo", this.ammo);
        tag.putInt("Weapons", this.weapons);
        tag.putInt("Materials", this.materials);
        tag.putBoolean("Night", this.night);
        tag.putBoolean("Closed", this.closed);
        tag.putInt("AlertRadius", this.alertRadius);
        tag.putInt("StaffCheck", this.staffCheckTimer);
        tag.putInt("RadioCall", this.radioCallTimer);
        return tag;
    }

    public static CampRecord load(CompoundTag tag) {
        UUID id = tag.hasUUID("Id") ? tag.getUUID("Id") : UUID.randomUUID();
        String name = tag.getString("Name");
        BlockPos center = BlockPos.of(tag.getLong("Center"));
        int radius = tag.getInt("Radius");
        UUID owner = tag.hasUUID("Owner") ? tag.getUUID("Owner") : null;
        BlockPos anchor = BlockPos.of(tag.getLong("Anchor"));

        CampRecord record = new CampRecord(id, name, anchor, radius, owner);
        record.center = center;
        record.gatePos = tag.contains("GatePos") ? BlockPos.of(tag.getLong("GatePos")) : null;
        if (tag.contains("Courtyard", Tag.TAG_LONG_ARRAY)) {
            long[] keys = tag.getLongArray("Courtyard");
            if (keys.length > 0) {
                record.setCourtyard(CampShape.ofKeys(keys));
            }
        }

        ListTag postList = tag.getList("Posts", Tag.TAG_COMPOUND);
        for (int i = 0; i < postList.size(); i++) {
            record.posts.add(CampPost.load(postList.getCompound(i)));
        }

        ListTag slotList = tag.getList("ModuleSlots", Tag.TAG_COMPOUND);
        for (int i = 0; i < slotList.size(); i++) {
            CampModuleSlot slot = CampModuleSlot.load(slotList.getCompound(i));
            if (slot != null) {
                record.moduleSlots.put(slot.getSlotId(), slot);
            }
        }

        ListTag poiList = tag.getList("Pois", Tag.TAG_COMPOUND);
        for (int i = 0; i < poiList.size(); i++) {
            CampPoi poi = CampPoi.load(poiList.getCompound(i));
            if (poi != null) {
                record.pois.add(poi);
            }
        }

        ListTag guardianList = tag.getList("Guardians", Tag.TAG_COMPOUND);
        for (int i = 0; i < guardianList.size(); i++) {
            CompoundTag pair = guardianList.getCompound(i);
            record.guardianPosts.put(pair.getUUID("Guard"), pair.getUUID("Post"));
        }

        ListTag residentList = tag.getList("Residents", Tag.TAG_COMPOUND);
        for (int i = 0; i < residentList.size(); i++) {
            CompoundTag entry = residentList.getCompound(i);
            if (entry.hasUUID("Resident")) {
                record.residents.add(entry.getUUID("Resident"));
            }
        }
        record.leaderIdentityId = tag.hasUUID("Leader") ? tag.getUUID("Leader") : null;
        record.populationInitialized = tag.getBoolean("PopulationInitialized");
        // Совместимость со старыми сохранениями: наличие текущих жителей
        // однозначно подтверждает, что лагерь уже был заселён.
        record.hadResidents = tag.getBoolean("HadResidents") || !record.residents.isEmpty();

        ListTag relationList = tag.getList("Relations", Tag.TAG_COMPOUND);
        for (int i = 0; i < relationList.size(); i++) {
            CompoundTag pair = relationList.getCompound(i);
            record.relations.put(pair.getUUID("Camp"),
                    CampRelation.byName(pair.getString("Relation")));
        }

        for (Tag element : tag.getList("Deliveries", Tag.TAG_COMPOUND)) {
            CompoundTag entry = (CompoundTag) element;
            for (Delivery.Stage stage : Delivery.Stage.values()) {
                if (entry.hasUUID("Player") && stage.name().equals(entry.getString("Stage"))) {
                    record.setDelivery(entry.getUUID("Player"),
                            new Delivery(entry.getLong("Day"), entry.getBoolean("Bread"), stage));
                }
            }
        }
        record.food = tag.getInt("Food");
        record.bread = tag.getInt("Bread");
        record.ammo = tag.getInt("Ammo");
        record.weapons = tag.getInt("Weapons");
        record.materials = tag.getInt("Materials");
        record.night = tag.getBoolean("Night");
        record.closed = tag.getBoolean("Closed");
        record.alertRadius = tag.getInt("AlertRadius");
        record.staffCheckTimer = tag.getInt("StaffCheck");
        record.radioCallTimer = tag.getInt("RadioCall");
        return record;
    }
}
