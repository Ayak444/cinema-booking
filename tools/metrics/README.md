# 重新量測類別 WMC

[本版逐類結果](../../docs/metrics-web.csv)使用 IntelliJ IDEA 2026.3 隨附的 Java PSI 解析器及 MetricsReloaded 1.12 的 `WeightedMethodComplexityCalculator`。範圍為 `src/main/java` 下具名類別，含 Web、Swing、服務與儲存層，排除測試、輔助工具和 JavaScript。

[Measure.java](Measure.java) 直接呼叫外掛的訪問器計算 WMC，僅覆寫回報方法來輸出類別名稱與數值。CSV 為此工具寫出的兩欄格式。用同一工具量測 Git 版本 `2833474`，31 個類別與[原始匯出檔](../../docs/metrics-reloaded.csv)的 Class 區段逐列相符，合計 202。原始檔 Project 的 v(G)tot 是另一個指標，沒有加進 WMC。

本版 46 個類別合計 **265**。相較基準，Web 套件增加 50，CinemaApplication 增加 2，BookingService 增加 1，Pricing 增加 2，DemoSchedule 增加 7，SqliteSession 增加 1。

## 在 IntelliJ IDEA 中核對

將 Maven 專案匯入並等候索引完成。確認 `src/main/java` 為正式程式碼，`src/test/java` 為測試碼。使用 MetricsReloaded 的 Calculate Metrics，選擇 Complexity metrics，限定正式 Java 來源，排除測試。匯出 CSV，逐類加總 Class 區段的 WMC 欄。不要將 Total 再加一次。

## 在本次量測環境中重跑

以下為 macOS 的實測路徑。IDE 隨附 JBR 用於載入外掛，專題本身仍用 JDK 17。路徑依安裝位置調整，從專案根目錄執行。

```sh
IDE="/Applications/IntelliJ IDEA.app/Contents"
MET="$HOME/Library/Application Support/JetBrains/IntelliJIdea2026.3/plugins/MetricsReloaded/lib"
CP="$MET/*:$IDE/plugins/Kotlin/kotlinc/lib/*"
J="$IDE/jbr/Contents/Home/bin"
mkdir -p target/metrics
"$J/javac" -proc:none -cp "$CP" -d target/metrics tools/metrics/Measure.java
"$J/java" -Didea.home.path="$IDE" -Djava.awt.headless=true -cp "target/metrics:$CP" Measure src/main/java > target/metrics/web.csv
diff -u docs/metrics-web.csv target/metrics/web.csv
```
