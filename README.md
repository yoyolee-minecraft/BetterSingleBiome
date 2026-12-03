# Better Single Biome

Minecraft **26.3** 的 Fabric 模組，提供更好的「單一生態域」世界類型，也可以選擇多個生態域。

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
- **地形規模**：一般、巨大生態域、巨大化，也可以選原版的「洞穴」與「浮空島嶼」特殊地形。
- **地形高度倍率**：0.1 到 4 倍，調整地形起伏的幅度（0.5 倍較平坦，2 倍山更高、谷更深）。海平面不會跟著改變。

### 單一大陸

讓陸地只出現在出生點周圍一定半徑內，外面是海洋或虛空。可以調整半徑、邊緣過渡寬度與海岸線變化。選「虛空」時大陸邊緣不會有水往外流，結構也不會生成在虛空區域。

海岸線變化用噪聲把海岸往內推或往外推，所以大陸會有海灣、半島，數值高時還會有離岸小島；形狀會隨世界種子改變。這個做法參考 [One Island](https://github.com/klinbee/One-Island)（MIT 授權）。下圖由左到右是 0、0.5、0.8（半徑 1000 格，每格 32 方塊）：

![海岸線](docs/coastline.png)

0.5.x 以前建立、使用單一大陸的世界沒有這個設定，載入後會維持圓形，不會在已生成的區塊旁接出不一樣的海岸。

### 浮空島

整個世界變成漂浮在虛空中的島嶼，可以用滑桿調整島嶼覆蓋率、大小、高度與厚度。出生點附近一定會有一座島。島嶼的下方是碗狀，邊緣會逐漸變薄，不會出現垂直的牆面；這個模式會關閉含水層，避免虛空裡出現懸空的水和熔岩。

島嶼噪聲的做法參考了 [Aetherial Islands](https://github.com/klinbee/Aetherial-Islands)（MIT 授權，Copyright (c) 2025 Klinbee），並改成可以在設定畫面中調整數值。授權全文見 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

### 結構頻率

可以設定全部結構的間距倍率（0.1 到 8 倍，數字越小越密集），也可以在結構清單裡逐一調整每種結構。

### 自訂生態域

可以在設定畫面中建立自己的生態域：選一個原版生態域作為底層（地形、地物、結構都沿用它），再修改下面這些項目。沒有修改的項目都和底層相同。建好的生態域和一般生態域一樣可以選用，也能和其他生態域混用。

| 分類 | 可調整的項目 |
| --- | --- |
| 氣候 | 溫度、降雨量、降雨／降雪開關、結冰（像寒凍海洋那樣局部結冰） |
| 顏色 | 草、樹葉、枯葉、水、天空、霧、水下霧，用調色盤挑選（色相條＋飽和度／亮度方塊＋色碼輸入＋常用顏色） |
| 草色效果 | 無、黑森林（偏暗）、沼澤（斑駁） |
| 氛圍 | 環境粒子（灰燼、孢子、櫻花花瓣、雪花、螢火蟲等 17 種）與數量、背景音樂改用其他生態域的 |
| 生物 | 自然生成改用其他生態域的、關閉敵對生物 |

- 定義存在 `config/bettersinglebiome/biomes/`，模組會自動產生一個資料包到 `config/bettersinglebiome/datapacks/`，所有世界都會載入。
- 新增或修改後要按「重新載入」重新開啟建立世界畫面，新的生態域才會出現。
- 自訂生態域會複製底層生態域的所有標籤，所以依標籤判斷的結構、生物與地物都會和底層一樣。
- 使用自訂生態域的世界必須一直保留這個定義；刪掉之後世界會無法載入。專用伺服器要把單人遊戲產生的整個 `config/bettersinglebiome/` 資料夾（包含 `biomes` 與 `datapacks`）複製到伺服器的同一個位置。玩家端不需要這些檔案。

模組或地獄、終界的生態域沒有原版主世界分布資料，選它們時會改用原版地形，這時可以借用其他生態域的地形。

### 複數生態域

可以同時選多個生態域，例如「沙漠＋莽原」或「平原＋草甸」。地形會取所有生態域區域的聯集；每個位置再依氣候選出最接近的生態域，所以每個生態域都會長在它在原版裡的地形上（草甸會在比平原高的地方）。溫度與濕度會拉伸到所選生態域涵蓋的範圍，讓它們分到合理的面積。

生態域分布圖（4096×4096 格，越亮越高）：

![生態域分布](docs/biome_maps.png)

| 組合 | 面積比例 |
| --- | --- |
| 沙漠＋莽原 | 51%／49% |
| 平原＋草甸 | 82%／18% |
| 雪原＋針葉林＋櫻花樹林 | 48%／50%／2% |

原版裡稀有的生態域（例如只出現在高地的櫻花樹林、草甸）在這裡也會比較少，這是刻意保留原版比例的結果。

### 地底洞穴生態域

原版單一生態域連地底都是同一個生態域，所以沒有繁茂洞穴、鐘乳石洞穴和深暗之域，也就沒有古城（[MC-256596](https://bugs.mojang.com/browse/MC-256596)）。這個模組會在原版會出現洞穴生態域的地底位置保留它們，三種可以分別開關，預設全開。深度是依改造後的地形計算，所以洞穴會在實際地表下方。和原版一樣，極少數位置（約 0.1%）的洞穴生態域會露出地表。

0.1.x 建立的世界沒有洞穴生態域，載入後會維持原樣，不會突然出現新的生態域。

### 地獄與終界

設定畫面的「其他維度」可以替地獄選一個或多個生態域（例如緋紅森林＋詭異森林），替終界選一個生態域。這兩個維度會保留自己的地形，所以不會出現原版「選地獄生態域卻長出主世界地形」的問題（[MC-258176](https://bugs-legacy.mojang.com/browse/MC-258176)）。多個地獄生態域會照原版的地獄氣候表分布。

主世界本身選地獄或終界生態域時，地形仍是主世界地形。地獄的地形只設計在 y 0 到 128 之間，直接放進主世界會在 y 0 以下留下虛空，所以這個模組不會自動替換。

### 水域

- **海洋流體**：預設、水、熔岩、無（空氣）。
- **海平面**：-64 到 320。
- **含水層**：開或關。注意關閉含水層會讓所有低於海平面的洞穴被流體填滿（舊版行為），想要乾燥的洞穴請把海洋流體設為「無」。

### 洞穴

- **噪聲洞穴**：起司、義大利麵、麵條洞穴與洞穴入口。
- **雕刻洞穴**：傳統隧道洞穴與峽谷。

### 生成內容

- **方塊替換**：替換地形與地表生成的方塊，例如把草地換成雪塊（讓冰刺、浮冰地塊這類只能長在雪塊上的地物也能生成）、把深板岩換成黑石。樹木、礦物等地物放置的方塊不受影響。
- **借用生物生成**：讓其他生態域的生物也自然生成，例如讓蘑菇島出現殭屍，或讓沙漠出現牛和豬。
- **借用其他生態域的地物**：例如替沙漠加入平原的樹（`trees_plains`），或從尖峭山峰加入綠寶石礦（`ore_emerald`）。加入的地物會在這個世界的所有生態域生成。
- **地物**：可以整個生成階段關閉（例如所有植被、所有礦物），也可以逐一關閉單一地物（例如只關掉 `ore_coal_upper`）。
- **結構**：會在此生態域生成的結構可以逐一關閉；其他結構可以「強制生成」，例如在平原生成沙漠神殿。被停用的結構不會出現在 `/locate` 與終界之眼的指向中，強制生成的結構則可以用 `/locate` 找到。部分結構會自己再檢查地形或周圍生態域（例如海底神殿），強制生成也可能不會出現。

### 自訂地形數值

「地形樣式」選「自訂」後，可以用滑桿直接設定大陸性、侵蝕度、奇異度的範圍。第一次切換時會以目前生態域的範圍為起點。

### 預覽與分享

- **地形預覽**：設定畫面右側會顯示約 3000 格範圍的俯視圖，每次改設定都會在背景重新計算（約 2 到 3 秒）。高度和水域用的是實際的地形計算，所以和生成結果一致；視窗太窄時會改成一個按鈕。
- **分享**：可以把設定複製成一段 JSON 文字、從剪貼簿匯入，或存成預設組合（存放在 `config/bettersinglebiome/presets/`）。

## 使用方式

### 單人遊戲

建立新世界 → 「更多」分頁 → 世界類型選「更好的單一生態域」→ 按「自訂」。

### 專用伺服器

`server.properties`：

```properties
level-type=bettersinglebiome\:single_biome
generator-settings={"biomes":["minecraft:desert","minecraft:savanna"],"fluid":"none","disabled_structures":["minecraft:village_desert"]}
```

`generator-settings` 可省略任何欄位，省略的會用預設值；不填生態域時是平原，不填 `cave_biomes` 時保留三種洞穴生態域。

### 完整設定格式

存在 `level.dat` 裡的設定，也可以用在資料包的 `worldgen/world_preset` 中（生成器 `type` 為 `bettersinglebiome:single_biome`）：

```json
{
  "biomes": ["minecraft:desert", "minecraft:savanna"],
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
  "cave_biomes": ["minecraft:lush_caves", "minecraft:dripstone_caves", "minecraft:deep_dark"],
  "disabled_steps": ["lakes", "fluid_springs"],
  "disabled_features": ["minecraft:patch_cactus"],
  "added_features": [
    {"step": "vegetal_decoration", "feature": "minecraft:trees_plains"},
    {"step": "underground_ores", "feature": "minecraft:ore_emerald"}
  ],
  "disabled_structures": ["minecraft:village_desert"],
  "forced_structures": ["minecraft:pillager_outpost"],
  "block_replacements": {"minecraft:grass_block": "minecraft:snow_block"},
  "spawn_biomes": ["minecraft:plains"],
  "terrain_height": 1.0,
  "continent": {"radius": 1500, "falloff": 300, "roughness": 0.5, "outside": "ocean"},
  "floating_islands": {"coverage": 0.4, "size": 1.0, "altitude": 100, "thickness": 48},
  "structure_spacing": 1.0,
  "structure_set_spacing": {"minecraft:villages": 0.5}
}
```

| 欄位 | 說明 |
| --- | --- |
| `biomes` | 一個或多個地表生態域。只有一個時也可以寫成 `"biome": "minecraft:desert"` |
| `cave_biomes` | 保留在地底的洞穴生態域，空清單代表不保留 |
| `added_features` | 從其他生態域借來的地物與它的生成階段 |
| `block_replacements` | 地形與地表方塊替換表（原方塊 → 新方塊） |
| `spawn_biomes` | 借用這些生態域的自然生物生成 |
| `terrain` | `biome`（符合生態域，預設）、`vanilla`（原版）、`custom`（使用 `custom_terrain`） |
| `terrain_biome` | 地形要模仿的生態域，省略時就是所有選中生態域的聯集 |
| `custom_terrain` | 自訂三個氣候維度的範圍，只在 `terrain` 為 `custom` 時使用 |
| `fluid` | `default`、`water`、`lava`、`none` |
| `terrain_height` | 地形起伏倍率，0.1 到 4 |
| `continent` | 單一大陸：`radius` 半徑、`falloff` 邊緣過渡寬度、`roughness` 海岸線變化 0 到 1（省略時為 0，也就是圓形）、`outside` 為 `ocean` 或 `void`。省略就沒有大陸限制 |
| `floating_islands` | 浮空島：`coverage` 0.05 到 0.95、`size` 0.2 到 5、`altitude` 32 到 256、`thickness` 4 到 160。省略就是一般地形 |
| `structure_spacing` | 所有結構的間距倍率，0.1 到 8 |
| `structure_set_spacing` | 個別結構組的間距倍率 |
| `disabled_steps` | 生成階段名稱：`raw_generation`、`lakes`、`local_modifications`、`underground_structures`、`surface_structures`、`strongholds`、`underground_ores`、`underground_decoration`、`fluid_springs`、`vegetal_decoration`、`top_layer_modification` |

## 效能

用自動測試伺服器實測生成同一批 64 個區塊（生態域、地形、地表、洞穴雕刻；不含樹木等地物、結構與光照），單執行緒，取三輪的中位數：

| 設定 | 每個區塊 |
| --- | --- |
| 原版一般世界 | 16.9 ms |
| 原版單一生態域 | 11.1 ms |
| 本模組，平原 | 15.1 ms |
| 本模組，沙漠＋莽原＋平原 | 18.8 ms |
| 本模組，平原＋單一大陸 | 15.0 ms |
| 本模組，浮空島 | 9.5 ms |

- 比原版單一生態域慢，主要是兩個原因：地形要投影到生態域的氣候範圍（約 3 ms），以及判斷洞穴生態域時要取樣氣候。原版單一生態域兩件事都不做，所以地形和洞穴生態域也都不會跟著生態域改變。
- 和原版一般世界相比，單一生態域設定差不多或更快，多個生態域約慢一成。
- 原版每生成一個區塊，會查詢周圍 17×17 個區塊的生態域，只為了知道要用哪些洞穴雕刻器。所有主世界生態域的雕刻器都一樣，所以本模組在這種情況下會跳過這些查詢；這讓平原從 18.7 ms 降到 15.1 ms。
- 浮空島比較快，因為大部分空間是空氣，而且沒有含水層。
- 實際遊戲中，地物、結構、光照與網路占的時間也不少，這部分和原版相同，所以整體差距會比上表小。

## 開發

需要 JDK 25。

```bash
./gradlew build
```

```bash
./gradlew runGametest
```

`runGametest` 會在無頭的測試伺服器上跑自動測試（不需要同意 EULA），內容包含存檔格式往返、舊存檔相容、各生態域地形差異、乾燥地形、流體、噪聲洞穴、地物與結構過濾、複數生態域分區、洞穴生態域、借用地物，以及 `server.properties` 設定。測試伺服器也會模擬 Lithium 改寫 `getSeaLevel()` 的情況。

```bash
./gradlew runClientGametest
```

`runClientGametest` 需要有螢幕的環境，會開啟建立世界畫面與自訂畫面並截圖，再建立一個沙漠世界檢查生成結果。截圖會放在 `build/clientGametest/screenshots`。

### 實作重點

- `NoiseBasedChunkGenerator` 在 26.3 是 `final`，所以模組仍使用原版生成器，設定放在自訂的 `SingleBiomeSource` 上，再由 mixin 換上改造後的地形設定與過濾後的地物，並讓生成器回報模組自己的 codec。存檔只會存設定，載入時重新建出地形。
- 改造後的地形設定在第一次使用時才計算，因為世界預設在解碼時，噪聲設定的註冊表可能還沒綁定。
