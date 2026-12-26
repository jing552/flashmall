# 演示商品图片说明

前端静态目录 `frontend/public/demo-products/` 存放了 27 张演示商品图，构建后会复制到 `frontend/dist/demo-products/`，数据库商品的 `imageUrl` 使用相对路径（如 `/demo-products/keyboard.jpg`），本地开发（Vite）与云端 nginx 静态站均可直接访问，不依赖运行时的第三方图片请求。

图片来源：Pexels 免费图库（<https://www.pexels.com/license/>），已按 4:3（900×675）裁剪压缩用于演示；正式商用/上线请核对 Pexels 许可并替换为自有商品实拍图或 OSS 图片。

| 文件名 | 对应演示商品 | 来源（Pexels） |
|---|---|---|
| `keyboard.jpg` | 机械键盘 Pro | <https://www.pexels.com/photo/36203655/> |
| `headphones.jpg` | 无线降噪耳机 | <https://www.pexels.com/photo/3394665/> |
| `power-bank.jpg` | 便携充电宝 | <https://www.pexels.com/photo/14706040/> |
| `table-lamp.jpg` | 北欧风台灯 | <https://www.pexels.com/photo/32168984/> |
| `bedding.jpg` | 纯棉四件套 | <https://www.pexels.com/photo/3755590/> |
| `desk-organizer.jpg` | 桌面收纳套装 | <https://www.pexels.com/photo/7054730/> |
| `backpack.jpg` | 简约双肩包 | <https://www.pexels.com/photo/18999333/> |
| `running-shoes.jpg` | 轻量运动跑鞋 | <https://www.pexels.com/photo/1670766/> |
| `drip-coffee.jpg` | 精品挂耳咖啡 | <https://www.pexels.com/photo/7658105/> |
| `oolong-tea.jpg` | 高山乌龙茶 | <https://www.pexels.com/photo/6351839/> |
| `notebook.jpg` | 精装手账本 | <https://www.pexels.com/photo/5712459/> |
| `design-book.jpg` | 《设计中的设计》 | <https://www.pexels.com/photo/9454347/> |
| `mouse.jpg` | 无线静音鼠标 | <https://www.pexels.com/photo/wireless-mouse-on-wooden-table-13328205/> |
| `speaker.jpg` | 桌面蓝牙音箱 | <https://www.pexels.com/photo/1279107/> |
| `smartwatch.jpg` | 轻智能运动手表 | <https://www.pexels.com/photo/393047/> |
| `candle.jpg` | 香薰蜡烛 | <https://www.pexels.com/photo/scented-candle-on-a-wooden-table-top-9765419/> |
| `tumbler.jpg` | 不锈钢保温随行杯 | <https://www.pexels.com/photo/insulated-stainless-steel-water-bottle-beside-a-lemon-fruit-7879832/> |
| `tote-bag.jpg` | 简约帆布托特包 | <https://www.pexels.com/photo/black-tote-bag-1214212/> |
| `earbuds.jpg` | 真无线蓝牙耳机 | <https://www.pexels.com/photo/white-wireless-earbuds-in-charging-case-33307532/> |
| `mug.jpg` | 陶瓷马克杯 | <https://www.pexels.com/photo/colorful-ceramic-mugs-on-wooden-board-40573791/> |
| `yoga-mat.jpg` | 防滑瑜伽垫 | <https://www.pexels.com/photo/close-up-shot-of-rolled-yoga-mat-9325341/> |
| `wood-lamp.jpg` | 原木桌面台灯 | <https://www.pexels.com/photo/modern-wooden-desk-lamp-in-minimalist-interior-38986380/> |
| `earbuds-air.jpg` | 开放式蓝牙耳机 Air（云端新增） | <https://www.pexels.com/photo/close-up-photography-of-earpods-in-a-case-10906757/> |
| `aroma-diffuser.jpg` | 超声波香薰加湿器（云端新增） | <https://www.pexels.com/photo/close-up-of-an-essential-oil-diffuser-standing-in-a-modern-interior-20444432/> |
| `outdoor-jacket.jpg` | 三合一户外冲锋衣（云端新增） | <https://www.pexels.com/photo/hiker-in-waterproof-jacket-in-forest-by-stream-9258084/> |
| `coffee-dripper.jpg` | 手冲咖啡滤杯套装（云端新增） | <https://www.pexels.com/photo/a-ceramic-pour-over-coffee-dripper-with-a-filter-8214439/> |
| `watercolor-palette.jpg` | 固体水彩颜料套装（云端新增） | <https://www.pexels.com/photo/vibrant-watercolor-set-with-brushes-and-paint-39379383/> |

本地与云端演示数据统一为 5 个分类（数码 / 家居生活 / 服饰鞋包 / 食品饮料 / 图书文创）、6 个卖家店铺；本地演示库 22 个在售商品，对应前 22 张图片；云端演示库 43 个在售商品（37 个存量 + 5 个新增多规格商品 + 测试店铺 2 个测试商品，共 27 张图片映射可用）。新增的“潮流数码二店”（无线静音鼠标、桌面蓝牙音箱、轻智能运动手表、真无线蓝牙耳机、开放式蓝牙耳机 Air）、“慢生活杂货铺”（香薰蜡烛、不锈钢保温随行杯、简约帆布托特包、陶瓷马克杯）、“运动出行馆”（防滑瑜伽垫、三合一户外冲锋衣）、“居家生活馆”（原木桌面台灯、超声波香薰加湿器）与“咖啡文创馆”（手冲咖啡滤杯套装、固体水彩颜料套装）用于丰富首页推荐、分类页加载更多与调试。

多规格示例：演示商品「机械键盘 Pro」配置「键位」（86键 / 68键）×「颜色」（黑色 / 白色）共 4 个 SKU；云端新增的「开放式蓝牙耳机 Air」（颜色 × 版本，4 SKU）、「超声波香薰加湿器」（颜色 × 容量，4 SKU）、「三合一户外冲锋衣」（颜色 × 尺码，6 SKU）、「手冲咖啡滤杯套装」（材质 × 规格，4 SKU）、「固体水彩颜料套装」（规格 × 配件，6 SKU）均独立定价与库存，共用各自新增主图；后续替换实拍图时可在商品编辑弹窗为单个 SKU 填写不同图片地址。
