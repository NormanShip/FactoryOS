# E08 练习：从样本决定变化

1. 对照四变体late p50/p95及ANALYZE实际行数。为什么本阶段不加入扫描100行的复合索引？还能否称“所有场景PRIMARY更快”？
2. 画出queryOnce计时起止，列出连接、prepare/bind、ResultSet读取/映射/关闭、哈希、HTTP是否在样本中。为何不能用这些数字宣称端到端HTTP提速倍数？
3. kind为PURCHASE_RECEIVE、limit=1，SQL取回两条序号10、20。页面应怎样输出？下一页after是什么？如果只取回10，nextAfter应怎样解释？
4. 为什么把sequence输出为字符串？怎样验证0、负数、超long以及重复参数？为什么4个slot是资源容量证据而非吞吐指标？
5. 旧合法命令含多个空格或TAB，V3应修改command_text吗？说明分类器、分批回填、checksum和旧编译产物迁移证据各自证明什么。
6. 新history页已快，stock命令是否也快？提出一个必须先测量的后续问题，并说明为什么不能直接加缓存回答它。
