# OmniSeed

遊んでいるだけで、ワールドの**シードを自動で特定する** Minecraft Java 版の mod です。
ネザーの岩盤・構造物・エンドの柱・バイオームなど、使える手がかりを全部まとめて計算します。

*A client-side Fabric mod that finds the world seed automatically from bedrock, structures, End pillars and biomes. The UI is in Japanese.*

| 必要なもの | |
|---|---|
| Minecraft | Java 版 **1.21.11** |
| mod ローダー | **Fabric** Loader 0.17.0 以上 |
| Fabric API | 無くても動きます |

## ダウンロードと入れ方

1. [**ダウンロードページ**](https://github.com/zqkmz/OmniSeed/releases/latest) を開き、`omniseed-○○.jar` をクリックして保存します（`Source code` は不要です）。
2. 保存した jar を、使っている環境の `mods` フォルダに入れます。
   - Prism Launcher なら、インスタンスを選んで「編集」→「Mod」→「ファイルを追加」でも入れられます。
3. Fabric 1.21.11 でゲームを起動します。

新しい版にするときは、古い `omniseed-○○.jar` を消してから入れてください。

> [!WARNING]
> シードを特定する mod を**禁止しているサーバーは多く、BAN されることがあります**。入れる前に、必ずサーバーのルールを確認してください。

## 使い方

1. ふつうに遊びます。読み込まれた場所から、自動でデータを集めます。
2. データがそろうと自動で計算し、チャットに緑色でシードが出ます。クリックするとコピーできます。

**一番早い方法は、ネザーを少し歩いてから、地上も少し歩くことです。** 掘る必要はありません。ネザーの岩盤からの計算は 1〜数分かかりますが、その間も遊んでいて大丈夫です。

`O` キーで、データの集まり具合と、次にすることが見られます。

| コマンド | 内容 |
|---|---|
| `/omniseed` | 画面を開く |
| `/omniseed seeds` | 今までに求めたシードの一覧 |
| `/omniseed crack` | 今すぐ計算（文字や短い数字のシードも試す） |
| `/omniseed stop` | 計算を止める |
| `/omniseed list` | 見つけた構造物の一覧 |
| `/omniseed clear` | 今の世界のデータを消す |
| `/omniseed threads 数` | 計算に使う CPU の数（少ないほど軽い） |

### シード一覧

`O` キー →「シード一覧」で、今までに求めたシードを見られます。サーバーのアドレスごとに分かれ、プロキシの先のサーバーや、ディメンションごとにシードが違うサーバーも別々に記録します。
同じ内容が `config/omniseed/seed-list.txt` にも保存されます。

## 使う手がかり

- **ネザーの岩盤**（床・天井）: 一番強い手がかりです
- **構造物**: 砂漠の寺院、ジャングルの寺院、ウィッチの小屋、イグルー、難破船、村、前哨基地、海底神殿、トライアルチャンバー、古代都市、ネザー要塞、砦の遺跡（一部の形だけ）、エンドシティ
- **エンドの柱**の高さ
- **地上の岩盤・バイオーム・サーバーが送ってくるハッシュ化シード**: 仕上げと答え合わせ

## 普通と違うサーバーへの対応

| サーバーの状態 | OmniSeed の動き |
|---|---|
| 地形が変わっている | 地形は使わず、岩盤と構造物で解きます |
| 構造物の配置が変えられている | 岩盤で解きます（構造物はシードマップの位置と合いません） |
| 岩盤が平らなど、普通と違う | 自動で気づいて使わず、構造物とエンドの柱で解きます |
| ハッシュ化シードが偽物 | 自動で気づいて無視します |
| ディメンションごとにシードが違う | 別々に解きます |
| 1.18 より前の古い場所が混ざっている | 場所ごとに分けて解き直します |

岩盤と構造物の両方が作り変えられている世界は、手がかりが無いため解けません。

## うまく動かないとき

[Issues](https://github.com/zqkmz/OmniSeed/issues) に、`O` キーの画面のスクリーンショットを付けて書いてください。

## 開発する人向け

Java 21 が必要です。

```
./gradlew build                 # jar を build/libs に作る
./gradlew runClientGameTest     # 本物のワールドを作って、検出から解析まで確かめる
```

- `core` … 計算（Minecraft のコードに依存しない）
- `detect` … 読み込まれたチャンクから手がかりを集める
- `client` … 画面・コマンド・保存
- `src/main/resources/assets/omniseed/signatures.txt.gz` は構造物を見分ける目印の一覧で、`SignatureGen` が Minecraft 本体のデータから作ったものです。

`gradle.properties` の `mod_version` を上げ、GitHub の「Releases」→「Draft a new release」で同じ番号のタグ（例: `v0.2.1`）を作って公開すると、数分で jar が自動で付きます。

## ライセンスと謝辞

[MIT License](LICENSE)

考え方は [SeedCrackerX](https://github.com/19MisterX98/seedcrackerX) と [Nether_Bedrock_Cracker](https://github.com/19MisterX98/Nether_Bedrock_Cracker) を参考にしました（コードは含んでいません）。

Minecraft の公式製品ではありません。Mojang や Microsoft とは関係ありません。
