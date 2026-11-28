package vn.minecraft.sophep;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.nio.charset.StandardCharsets;
import java.util.*;

public class SoPhepPlugin extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {

    private NamespacedKey skullKey;
    private NamespacedKey sealAppliedKey;
    private NamespacedKey sealItemKey;

    // UUID cố định để đảm bảo KHÔNG BAO GIỜ cộng dồn chỉ số
    private static final UUID DAMAGE_UUID = UUID.fromString("a1b2c3d4-1111-2222-3333-000000000001");
    private static final UUID SPEED_UUID  = UUID.fromString("a1b2c3d4-1111-2222-3333-000000000002");
    private static final UUID HEALTH_UUID = UUID.fromString("a1b2c3d4-1111-2222-3333-000000000003");
    private static final UUID ARMOR_UUID  = UUID.fromString("a1b2c3d4-1111-2222-3333-000000000004");

    private final Map<UUID, String> lastActiveState = new HashMap<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        this.skullKey = new NamespacedKey(this, "skull_id");
        this.sealAppliedKey = new NamespacedKey(this, "applied_seal");
        this.sealItemKey = new NamespacedKey(this, "seal_item_id");

        getServer().getPluginManager().registerEvents(this, this);
        if (getCommand("sophep") != null) {
            getCommand("sophep").setExecutor(this);
            getCommand("sophep").setTabCompleter(this);
        }

        long interval = getConfig().getLong("settings.check-interval-ticks", 10L);
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            for (Player player : Bukkit.getOnlinePlayers()) {
                updatePlayerSkullStats(player);
            }
        }, 20L, interval);

        getLogger().info("SoPhepSystem da bat thanh cong!");
    }

    @Override
    public void onDisable() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            removeAllModifiers(player);
        }
    }

    // ==========================================
    // TẠO VẬT PHẨM SỌ & ẤN
    // ==========================================
    public ItemStack createSkullItem(String skullId, String appliedSealId) {
        ConfigurationSection sec = getConfig().getConfigurationSection("skulls." + skullId);
        if (sec == null) return null;

        Material mat = Material.matchMaterial(sec.getString("material", "PLAYER_HEAD"));
        if (mat == null) mat = Material.PLAYER_HEAD;

        ItemStack item = new ItemStack(mat);
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return item;

        int cmd = sec.getInt("custom-model-data", 0);
        if (cmd > 0) meta.setCustomModelData(cmd);

        // [MỚI] Texture Base64 cho đầu lâu (tùy chọn) - chỉ có tác dụng khi material là PLAYER_HEAD
        String texture = sec.getString("skull-texture", "");
        if (texture != null && !texture.isBlank() && meta instanceof SkullMeta skullMeta) {
            String value = texture.trim();
            // UUID tạo từ chính texture -> các Sọ giống nhau sẽ xếp chồng (stack) được
            PlayerProfile profile = Bukkit.createProfile(UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8)), null);
            profile.setProperty(new ProfileProperty("textures", value));
            skullMeta.setPlayerProfile(profile);
        }

        meta.setDisplayName(color(sec.getString("name", "&7Sọ phép")));

        double dmg = sec.getDouble("stats.damage", 0);
        double spd = sec.getDouble("stats.attack-speed-percent", 0);
        double hearts = sec.getDouble("stats.hearts", 0);
        double armor = sec.getDouble("stats.armor", 0);

        String socketDisplay = sec.getString("empty-socket-text", "&8< Ô lửa trống >");
        boolean hasSocket = sec.getBoolean("has-socket", true);

        if (appliedSealId != null && !appliedSealId.isEmpty()) {
            ConfigurationSection sealSec = getConfig().getConfigurationSection("seals." + appliedSealId);
            if (sealSec != null) {
                dmg += sealSec.getDouble("bonus-stats.damage", 0);
                spd += sealSec.getDouble("bonus-stats.attack-speed-percent", 0);
                hearts += sealSec.getDouble("bonus-stats.hearts", 0);
                armor += sealSec.getDouble("bonus-stats.armor", 0);
                socketDisplay = sealSec.getString("socket-display", socketDisplay);
            }
        }

        List<String> lore = new ArrayList<>();
        lore.add("");
        if (dmg != 0) lore.add(color("&7+" + formatNum(dmg) + " Sát Thương"));
        if (spd != 0) lore.add(color("&7+" + formatNum(spd) + "% Tốc Độ Đánh"));
        if (hearts != 0) lore.add(color("&7+" + formatNum(hearts) + " Tim"));
        if (armor != 0) lore.add(color("&7+" + formatNum(armor) + " Giáp"));
        lore.add("");
        lore.add(color(sec.getString("tier-line", "&7✦ ✦ ✦ THƯỜNG ✦ ✦ ✦")));
        lore.add(color(sec.getString("sub-name", "&7* Sọ phép")));
        lore.add(color("&8" + sec.getString("tag-id", "#" + skullId)));
        lore.add(color("&7(Đặt lên Hotbar để kích hoạt!)"));
        if (hasSocket) {
            lore.add("");
            lore.add(color(socketDisplay));
        }

        meta.setLore(lore);
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_UNBREAKABLE);

        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(skullKey, PersistentDataType.STRING, skullId);
        if (appliedSealId != null && !appliedSealId.isEmpty()) {
            pdc.set(sealAppliedKey, PersistentDataType.STRING, appliedSealId);
        }

        item.setItemMeta(meta);
        return item;
    }

    public ItemStack createSealItem(String sealId) {
        ConfigurationSection sec = getConfig().getConfigurationSection("seals." + sealId);
        if (sec == null) return null;

        Material mat = Material.matchMaterial(sec.getString("item-material", "BLAZE_POWDER"));
        if (mat == null) mat = Material.BLAZE_POWDER;

        ItemStack item = new ItemStack(mat);
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return item;

        int cmd = sec.getInt("custom-model-data", 0);
        if (cmd > 0) meta.setCustomModelData(cmd);

        meta.setDisplayName(color(sec.getString("item-name", "&6Hỏa Ấn")));
        List<String> lore = new ArrayList<>();
        for (String line : sec.getStringList("item-lore")) {
            lore.add(color(line));
        }
        meta.setLore(lore);

        meta.getPersistentDataContainer().set(sealItemKey, PersistentDataType.STRING, sealId);
        item.setItemMeta(meta);
        return item;
    }

    // ==========================================
    // LOGIC QUÉT HOTBAR (CHỈ LẤY 1 SỌ DUY NHẤT)
    // ==========================================
    public void updatePlayerSkullStats(Player player) {
        if (!player.isOnline()) return;

        ItemStack activeSkull = null;

        // Quét từ ô 0 đến ô 8 (Hotbar). Gặp cái đầu tiên là DỪNG NGAY -> Không bao giờ cộng dồn!
        for (int slot = 0; slot <= 8; slot++) {
            ItemStack item = player.getInventory().getItem(slot);
            if (isSkull(item)) {
                activeSkull = item;
                break;
            }
        }

        if (activeSkull == null) {
            if (lastActiveState.containsKey(player.getUniqueId())) {
                removeAllModifiers(player);
                lastActiveState.remove(player.getUniqueId());
            }
            return;
        }

        ItemMeta meta = activeSkull.getItemMeta();
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        String skullId = pdc.get(skullKey, PersistentDataType.STRING);
        String sealId = pdc.getOrDefault(sealAppliedKey, PersistentDataType.STRING, "");

        String stateSignature = skullId + ":" + sealId;
        if (stateSignature.equals(lastActiveState.get(player.getUniqueId()))) {
            return; // Trạng thái không đổi, không cần ghi đè lại
        }

        ConfigurationSection sec = getConfig().getConfigurationSection("skulls." + skullId);
        if (sec == null) {
            removeAllModifiers(player);
            lastActiveState.remove(player.getUniqueId());
            return;
        }

        double dmg = sec.getDouble("stats.damage", 0);
        double spdPercent = sec.getDouble("stats.attack-speed-percent", 0);
        double hearts = sec.getDouble("stats.hearts", 0);
        double armor = sec.getDouble("stats.armor", 0);

        if (!sealId.isEmpty()) {
            ConfigurationSection sealSec = getConfig().getConfigurationSection("seals." + sealId);
            if (sealSec != null) {
                dmg += sealSec.getDouble("bonus-stats.damage", 0);
                spdPercent += sealSec.getDouble("bonus-stats.attack-speed-percent", 0);
                hearts += sealSec.getDouble("bonus-stats.hearts", 0);
                armor += sealSec.getDouble("bonus-stats.armor", 0);
            }
        }

        applyModifier(player, Attribute.GENERIC_ATTACK_DAMAGE, DAMAGE_UUID, "sophep_dmg", dmg, AttributeModifier.Operation.ADD_NUMBER);
        applyModifier(player, Attribute.GENERIC_ATTACK_SPEED, SPEED_UUID, "sophep_spd", spdPercent / 100.0, AttributeModifier.Operation.ADD_SCALAR);
        applyModifier(player, Attribute.GENERIC_MAX_HEALTH, HEALTH_UUID, "sophep_hp", hearts * 2.0, AttributeModifier.Operation.ADD_NUMBER);
        applyModifier(player, Attribute.GENERIC_ARMOR, ARMOR_UUID, "sophep_armor", armor, AttributeModifier.Operation.ADD_NUMBER);
        clampHealth(player);

        lastActiveState.put(player.getUniqueId(), stateSignature);

        String msg = getConfig().getString("settings.activate-actionbar", "");
        if (!msg.isEmpty()) {
            String skullName = sec.getString("name", skullId);
            sendActionBar(player, msg.replace("%skull_name%", skullName));
        }
    }

    private void applyModifier(Player player, Attribute attr, UUID uuid, String name, double amount, AttributeModifier.Operation op) {
        AttributeInstance inst = player.getAttribute(attr);
        if (inst == null) return;

        for (AttributeModifier mod : new ArrayList<>(inst.getModifiers())) {
            if (mod.getUniqueId().equals(uuid)) {
                inst.removeModifier(mod);
            }
        }

        if (amount != 0) {
            inst.addModifier(new AttributeModifier(uuid, name, amount, op));
        }
    }

    private void removeAllModifiers(Player player) {
        removeMod(player, Attribute.GENERIC_ATTACK_DAMAGE, DAMAGE_UUID);
        removeMod(player, Attribute.GENERIC_ATTACK_SPEED, SPEED_UUID);
        removeMod(player, Attribute.GENERIC_MAX_HEALTH, HEALTH_UUID);
        removeMod(player, Attribute.GENERIC_ARMOR, ARMOR_UUID);
        clampHealth(player);
    }

    private void removeMod(Player player, Attribute attr, UUID uuid) {
        AttributeInstance inst = player.getAttribute(attr);
        if (inst == null) return;
        for (AttributeModifier mod : new ArrayList<>(inst.getModifiers())) {
            if (mod.getUniqueId().equals(uuid)) {
                inst.removeModifier(mod);
            }
        }
    }

    // [MỚI] Không để máu hiện tại vượt quá máu tối đa sau khi tháo/đổi Sọ
    private void clampHealth(Player player) {
        AttributeInstance maxHealth = player.getAttribute(Attribute.GENERIC_MAX_HEALTH);
        if (maxHealth == null || player.isDead()) return;
        double health = player.getHealth();
        if (health <= 0) return;
        player.setHealth(Math.min(health, maxHealth.getValue()));
    }

    private boolean isSkull(ItemStack item) {
        if (item == null || item.getType() == Material.AIR || !item.hasItemMeta()) return false;
        return item.getItemMeta().getPersistentDataContainer().has(skullKey, PersistentDataType.STRING);
    }

    // ==========================================
    // SỰ KIỆN KHẢM ẤN & CẬP NHẬT TÚI ĐỒ
    // ==========================================
    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;

        ItemStack cursor = event.getCursor();
        ItemStack current = event.getCurrentItem();

        // Xử lý kéo thả Ấn vào Sọ
        if (cursor != null && current != null && cursor.hasItemMeta() && current.hasItemMeta()) {
            PersistentDataContainer cursorPdc = cursor.getItemMeta().getPersistentDataContainer();
            PersistentDataContainer targetPdc = current.getItemMeta().getPersistentDataContainer();

            if (cursorPdc.has(sealItemKey, PersistentDataType.STRING) && targetPdc.has(skullKey, PersistentDataType.STRING)) {
                String skullId = targetPdc.get(skullKey, PersistentDataType.STRING);
                String sealId = cursorPdc.get(sealItemKey, PersistentDataType.STRING);
                ConfigurationSection skullSec = getConfig().getConfigurationSection("skulls." + skullId);

                if (skullSec != null && skullSec.getBoolean("has-socket", true)) {
                    // [SỬA] Luôn hủy thao tác gốc để không bị tráo đồ ngoài ý muốn
                    event.setCancelled(true);

                    if (current.getAmount() > 1) {
                        player.sendMessage(color("&cVui lòng tách riêng 1 Sọ ra trước khi khảm Ấn!"));
                        return;
                    }

                    // [MỚI] Sọ đã khảm Ấn rồi thì không khảm thêm (tránh mất Ấn vô ích)
                    if (targetPdc.has(sealAppliedKey, PersistentDataType.STRING)) {
                        player.sendMessage(color("&cSọ này đã được khảm Ấn rồi!"));
                        return;
                    }

                    // Trừ 1 viên Ấn trên con trỏ chuột
                    if (cursor.getAmount() > 1) {
                        ItemStack remaining = cursor.clone();
                        remaining.setAmount(cursor.getAmount() - 1);
                        event.setCursor(remaining);
                    } else {
                        event.setCursor(null);
                    }

                    // Tạo lại Sọ mới đã khảm Ấn
                    ItemStack upgradedSkull = createSkullItem(skullId, sealId);
                    event.setCurrentItem(upgradedSkull);

                    player.playSound(player.getLocation(), Sound.BLOCK_ANVIL_USE, 1.0f, 1.2f);
                    player.sendMessage(color("&aKhảm ấn thành công vào " + skullSec.getString("name", "Sọ phép") + "&a!"));
                }
            }
        }

        Bukkit.getScheduler().runTask(this, () -> updatePlayerSkullStats(player));
    }

    @EventHandler
    public void onHeld(PlayerItemHeldEvent event) {
        Bukkit.getScheduler().runTask(this, () -> updatePlayerSkullStats(event.getPlayer()));
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent event) {
        Bukkit.getScheduler().runTask(this, () -> updatePlayerSkullStats(event.getPlayer()));
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        lastActiveState.remove(player.getUniqueId());
        // [MỚI] Dọn chỉ số còn sót lại (ví dụ lần trước server bị crash khi người chơi đang online)
        removeAllModifiers(player);
        Bukkit.getScheduler().runTaskLater(this, () -> updatePlayerSkullStats(player), 5L);
    }

    // [MỚI] Hồi sinh -> áp lại chỉ số (chỉ số có thể bị game xóa khi chết / qua cổng End)
    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        lastActiveState.remove(player.getUniqueId());
        Bukkit.getScheduler().runTaskLater(this, () -> updatePlayerSkullStats(player), 5L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        removeAllModifiers(event.getPlayer());
        lastActiveState.remove(event.getPlayer().getUniqueId());
    }

    // ==========================================
    // LỆNH ADMIN /SOPHEP
    // ==========================================
    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("sophep.admin")) {
            sender.sendMessage(color("&cBạn không có quyền dùng lệnh này."));
            return true;
        }

        if (args.length == 0) {
            sendUsage(sender);
            return true;
        }

        if (args[0].equalsIgnoreCase("reload")) {
            reloadConfig();
            lastActiveState.clear();
            for (Player p : Bukkit.getOnlinePlayers()) updatePlayerSkullStats(p);
            sender.sendMessage(color("&aĐã tải lại cấu hình SoPhepSystem!"));
            return true;
        }

        if (args.length >= 3 && (args[0].equalsIgnoreCase("give") || args[0].equalsIgnoreCase("an"))) {
            Player target = Bukkit.getPlayer(args[1]);
            if (target == null) {
                sender.sendMessage(color("&cKhông tìm thấy người chơi: " + args[1]));
                return true;
            }

            String id = args[2];
            int amount = 1;
            if (args.length >= 4) {
                try {
                    amount = Math.max(1, Integer.parseInt(args[3]));
                } catch (NumberFormatException ignored) {}
            }

            ItemStack item = args[0].equalsIgnoreCase("give") ? createSkullItem(id, null) : createSealItem(id);
            if (item == null) {
                sender.sendMessage(color("&cKhông tìm thấy ID '" + id + "' trong config.yml!"));
                return true;
            }

            item.setAmount(amount);
            Map<Integer, ItemStack> leftover = target.getInventory().addItem(item);
            // [MỚI] Túi đầy thì thả phần còn lại xuống đất để không bị mất vật phẩm
            for (ItemStack rest : leftover.values()) {
                target.getWorld().dropItemNaturally(target.getLocation(), rest);
            }
            sender.sendMessage(color("&aĐã trao " + amount + "x " + item.getItemMeta().getDisplayName() + " &acho " + target.getName()));
            return true;
        }

        // [SỬA] Gõ thiếu tham số thì hiện hướng dẫn thay vì im lặng
        sendUsage(sender);
        return true;
    }

    private void sendUsage(CommandSender sender) {
        sender.sendMessage(color("&e/sophep give <người_chơi> <id_sọ> [số_lượng]"));
        sender.sendMessage(color("&e/sophep an <người_chơi> <id_ấn> [số_lượng]"));
        sender.sendMessage(color("&e/sophep reload"));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission("sophep.admin")) return Collections.emptyList();
        if (args.length == 1) return Arrays.asList("give", "an", "reload");
        if (args.length == 2 && (args[0].equalsIgnoreCase("give") || args[0].equalsIgnoreCase("an"))) return null;
        if (args.length == 3) {
            if (args[0].equalsIgnoreCase("give") && getConfig().getConfigurationSection("skulls") != null) {
                return new ArrayList<>(getConfig().getConfigurationSection("skulls").getKeys(false));
            }
            if (args[0].equalsIgnoreCase("an") && getConfig().getConfigurationSection("seals") != null) {
                return new ArrayList<>(getConfig().getConfigurationSection("seals").getKeys(false));
            }
        }
        return Collections.emptyList();
    }

    // [SỬA] Gửi ActionBar bằng API Spigot/BungeeChat (có sẵn trong Paper, không bị đánh dấu lỗi thời)
    private void sendActionBar(Player player, String text) {
        player.spigot().sendMessage(
                net.md_5.bungee.api.ChatMessageType.ACTION_BAR,
                net.md_5.bungee.api.chat.TextComponent.fromLegacyText(color(text)));
    }

    private String color(String s) {
        return ChatColor.translateAlternateColorCodes('&', s);
    }

    private String formatNum(double val) {
        if (val == (long) val) return String.format("%d", (long) val);
        return String.valueOf(val);
    }
}
