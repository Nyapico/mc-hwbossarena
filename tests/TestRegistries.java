package jp.chiikawa.hwbossarena;

import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.bukkit.Color;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionEffectTypeCategory;

/** Minimal registries for Paper API static fields; no server is created. */
final class TestRegistries {
    static void install() throws Exception {
        Map<String, Object> values = new HashMap<>();
        RegistryAccess access = (RegistryAccess) Proxy.newProxyInstance(RegistryAccess.class.getClassLoader(), new Class<?>[]{RegistryAccess.class},
                (p, m, a) -> {
                    String registry = a[0] instanceof RegistryKey<?> key ? key.key().value() : ((Class<?>) a[0]).getSimpleName();
                    return Proxy.newProxyInstance(Registry.class.getClassLoader(), new Class<?>[]{Registry.class}, (q, n, b) -> {
                        if (n.getName().equals("get") || n.getName().equals("getOrThrow")) {
                            NamespacedKey name = (NamespacedKey) b[0];
                            return values.computeIfAbsent(registry + "/" + name, ignored -> switch (registry) {
                                case "mob_effect", "PotionEffectType" -> new Potion(name);
                                case "item", "ItemType" -> keyed(org.bukkit.inventory.ItemType.Typed.class, name);
                                case "block", "BlockType" -> keyed(org.bukkit.block.BlockType.class, name);
                                case "attribute", "Attribute" -> keyed(Attribute.class, name);
                                case "damage_type", "DamageType" -> keyed(org.bukkit.damage.DamageType.class, name);
                                case "entity_type", "EntityType" -> org.bukkit.entity.EntityType.valueOf(name.getKey().toUpperCase(java.util.Locale.ROOT));
                                case "particle_type", "Particle" -> org.bukkit.Particle.valueOf(name.getKey().toUpperCase(java.util.Locale.ROOT));
                                default -> null;
                            });
                        }
                        return null;
                    });
                });
        Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
        Field singleton = unsafeClass.getDeclaredField("theUnsafe"); singleton.setAccessible(true);
        Object unsafe = singleton.get(null);
        Class<?> holder = Class.forName("io.papermc.paper.registry.RegistryAccessHolder");
        Field instance = holder.getDeclaredField("INSTANCE");
        Object base = unsafeClass.getMethod("staticFieldBase", Field.class).invoke(unsafe, instance);
        long offset = (long) unsafeClass.getMethod("staticFieldOffset", Field.class).invoke(unsafe, instance);
        unsafeClass.getMethod("putObject", Object.class, long.class, Object.class).invoke(unsafe, base, offset, Optional.of(access));
    }
    private static Object keyed(Class<?> type, NamespacedKey name) {
        return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (p, m, a) -> switch (m.getName()) {
            case "typed" -> p;
            case "createItemStack" -> new TestStack(name);
            case "isAir" -> java.util.Set.of("air", "cave_air", "void_air").contains(name.getKey());
            case "getKey" -> name;
            case "key" -> name;
            case "toString" -> name.toString();
            case "hashCode" -> System.identityHashCode(p);
            case "equals" -> p == a[0];
            default -> null;
        });
    }
    private static final class TestStack extends org.bukkit.inventory.ItemStack {
        private final NamespacedKey key;
        private org.bukkit.inventory.meta.ItemMeta meta;
        private org.bukkit.NamespacedKey itemModel;
        TestStack(NamespacedKey key) {
            super(); this.key = key;
            meta = (org.bukkit.inventory.meta.ItemMeta) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[]{org.bukkit.inventory.meta.ItemMeta.class}, (p,m,a) -> switch(m.getName()) {
                        case "clone" -> p;
                        case "setItemModel" -> {itemModel=(org.bukkit.NamespacedKey)a[0];yield null;}
                        case "getItemModel" -> itemModel;
                        case "hasItemModel" -> itemModel!=null;
                        default -> null;
                    });
        }
        @Override public org.bukkit.Material getType() { return org.bukkit.Material.matchMaterial(key.getKey()); }
        @Override public org.bukkit.inventory.meta.ItemMeta getItemMeta() { return meta; }
        @Override public boolean setItemMeta(org.bukkit.inventory.meta.ItemMeta value) { meta = value; return true; }
        @Override public org.bukkit.inventory.ItemStack clone() { return this; }
    }
    private static final class Potion extends PotionEffectType {
        private final NamespacedKey key;
        Potion(NamespacedKey key) { this.key = key; }
        public PotionEffect createEffect(int duration, int amplifier) { return new PotionEffect(this, duration, amplifier); }
        public boolean isInstant() { return false; }
        public PotionEffectTypeCategory getCategory() { return PotionEffectTypeCategory.NEUTRAL; }
        public Color getColor() { return Color.WHITE; }
        public double getDurationModifier() { return 1; }
        public int getId() { return key.hashCode(); }
        public String getName() { return key.getKey(); }
        public NamespacedKey getKey() { return key; }
        public String getTranslationKey() { return key.toString(); }
        public String translationKey() { return key.toString(); }
        public Map<Attribute, AttributeModifier> getEffectAttributes() { return Map.of(); }
        public double getAttributeModifierAmount(Attribute attribute, int amplifier) { return 0; }
        public Category getEffectCategory() { return Category.NEUTRAL; }
    }
}
