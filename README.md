# Better Single Biome

Minecraft **26.3** 的 Fabric 模組，提供更好的「單一生態域」世界類型。

原版單一生態域有兩個問題：

1. 不管選哪個生態域，地形都是一般主世界的地形，所以一定有海洋和河流。
2. 幾乎沒辦法自訂要生成什麼、不生成什麼。

## 功能

### 地形會符合生態域

選「沙漠」就會得到原版沙漠所在地帶的地形，選「尖峭山峰」就是整片高山，選「沼澤」就是貼近海平面的濕地。

原理：原版地形由三個氣候噪聲決定（大陸性、侵蝕度、奇異度）。模組會讀取原版的生態域分布表，找出所選生態域在這三個維度上會出現的區域，再把噪聲值投影進這個區域。所有原版地形樣條、地表高度估算、含水層與出生點搜尋都會一起改變，不需要複製任何原版地形數值。

用 4096×4096 格的範圍、種子 12345 實測（水面比例＝地表被流體覆蓋的欄位比例）：

| 設定 | 平均地表高度 | 水面比例 |
| --- | --- | --- |
| 原版地形（平原） | 74 | 33% |
| 平原 | 80 | 0.5% |
| 森林 | 92 | 0.5% |
| 沙漠 | 73 | 0.6% |
| 尖峭山峰 | 187 | 0.3% |
| 沼澤 | 64 | 22% |
| 溫暖海洋 | 40 | 100% |

俯視圖（每格 32 方塊，藍色是水，越亮越高）：

![地形預覽](docs/terrain_preview.png)

其他地形選項：

- **借用其他生態域的地形**：例如「沙漠生態域＋尖峭山峰地形」。
- **原版地形**：和原版單一生態域相同。
- **河流與海岸**（預設關閉）：關閉時會排除河谷和低窪海岸，陸地生態域幾乎不會有水。海洋、河流、沙灘這類生態域會自動保留水域地形。
- **地形規模**：一般、巨大生態域、巨大化。

模組或地獄、終界的生態域沒有原版主世界分布資料，選它們時會改用原版地形，這時可以借用其他生態域的地形。

### 水域

- **海洋流體**：預設、水、熔岩、無（空氣）。
- **海平面**：-64 到 320。
- **含水層**：開或關。注意關閉含水層會讓所有低於海平面的洞穴被流體填滿（舊版行為），想要乾燥的洞穴請把海洋流體設為「無」。

### 洞穴

- **噪聲洞穴**：起司、義大利麵、麵條洞穴與洞穴入口。
- **雕刻洞穴**：傳統隧道洞穴與峽谷。

### 生成內容

- **地物**：可以整個生成階段關閉（例如所有植被、所有礦物），也可以逐一關閉單一地物（例如只關掉 `ore_coal_upper`）。
- **結構**：會在此生態域生成的結構可以逐一關閉；其他結構可以「強制生成」，例如在平原生成沙漠神殿。被停用的結構不會出現在 `/locate` 與終界之眼的指向中，強制生成的結構則可以用 `/locate` 找到。部分結構會自己再檢查地形或周圍生態域（例如海底神殿），強制生成也可能不會出現。

## 使用方式

### 單人遊戲

建立新世界 → 「更多」分頁 → 世界類型選「更好的單一生態域」→ 按「自訂」。

### 專用伺服器

`server.properties`：

```properties
level-type=bettersinglebiome\:single_biome
generator-settings={"biome":"minecraft:desert","fluid":"none","disabled_structures":["minecraft:village_desert"]}
```

`generator-settings` 可省略任何欄位，省略的會用預設值；不填 `biome` 時是平原。

### 完整設定格式

存在 `level.dat` 裡的設定，也可以用在資料包的 `worldgen/world_preset` 中（生成器 `type` 為 `bettersinglebiome:single_biome`）：

```json
{
  "biome": "minecraft:desert",
  "settings": "minecraft:overworld",
  "terrain": "biome",
  "terrain_biome": "minecraft:jagged_peaks",
  "custom_terrain": {
    "continentalness": [0.1, 1.0],
    "erosion": [-0.4, 0.2],
    "weirdness": [0.3, 0.9]
  },
  "rivers_and_coasts": false,
  "sea_level": 63,
  "fluid": "default",
  "aquifers": true,
  "noise_caves": true,
  "carvers": true,
  "disabled_steps": ["lakes", "fluid_springs"],
  "disabled_features": ["minecraft:patch_cactus"],
  "disabled_structures": ["minecraft:village_desert"],
  "forced_structures": ["minecraft:pillager_outpost"]
}
```

| 欄位 | 說明 |
| --- | --- |
| `terrain` | `biome`（符合生態域，預設）、`vanilla`（原版）、`custom`（使用 `custom_terrain`） |
| `terrain_biome` | 地形要模仿的生態域，省略時就是 `biome` |
| `custom_terrain` | 自訂三個氣候維度的範圍，只在 `terrain` 為 `custom` 時使用 |
| `fluid` | `default`、`water`、`lava`、`none` |
| `disabled_steps` | 生成階段名稱：`raw_generation`、`lakes`、`local_modifications`、`underground_structures`、`surface_structures`、`strongholds`、`underground_ores`、`underground_decoration`、`fluid_springs`、`vegetal_decoration`、`top_layer_modification` |

## 開發

需要 JDK 25。

```bash
./gradlew build
```

```bash
./gradlew runGametest
```

`runGametest` 會在無頭的測試伺服器上跑自動測試（不需要同意 EULA），內容包含存檔格式往返、各生態域地形差異、乾燥地形、流體、噪聲洞穴、地物與結構過濾，以及 `server.properties` 設定。

```bash
./gradlew runClientGametest
```

`runClientGametest` 需要有螢幕的環境，會開啟建立世界畫面與自訂畫面並截圖，再建立一個沙漠世界檢查生成結果。截圖會放在 `build/clientGametest/screenshots`。

### 實作重點

- `NoiseBasedChunkGenerator` 在 26.3 是 `final`，所以模組仍使用原版生成器，設定放在自訂的 `SingleBiomeSource` 上，再由 mixin 換上改造後的地形設定與過濾後的地物，並讓生成器回報模組自己的 codec。存檔只會存設定，載入時重新建出地形。
- 改造後的地形設定在第一次使用時才計算，因為世界預設在解碼時，噪聲設定的註冊表可能還沒綁定。
