# 演示商品图片说明

前端静态目录 `frontend/public/demo-products/` 存放了 12 张演示商品图，构建后会复制到 `frontend/dist/demo-products/`，数据库商品的 `imageUrl` 使用相对路径（如 `/demo-products/keyboard.jpg`），本地开发（Vite）与云端 nginx 静态站均可直接访问，不依赖运行时的第三方图片请求。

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

本地 MySQL 中的 5 个开发测试商品（机械键盘 Pro、无线降噪耳机、便携充电宝、轻量运动跑鞋、简约双肩包）已映射到对应图片并统一了分类名称（数码 / 影音数码 / 运动户外 / 箱包服饰）、商品描述与价格；云端演示数据 12 个商品按商品名映射到上述 12 张图片。
