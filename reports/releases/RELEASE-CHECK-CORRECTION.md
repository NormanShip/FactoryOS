# 发布检查器修订记录

2026-10-04。E12业务、网络、CI、干净导出和独立阅读均通过，era-12已真实建立。最后新增的发布一致性检查器首次执行失败，原样保留在all-stages.json/.txt：E00—E02的早期清单只记录clean_release_evidence，没有后来record_release生成的checks数组。

最小修正只限tools/verify_releases.py：仅这三个明确早期阶段允许按其实际clean记录检查；E03及以后仍要求checks数组且必须包含clean记录。真实commit/tree、progress的verified/commit、实际PASS/退出0证据检查继续保留。不重写早期清单，也不移动任何阶段标签。

实际重跑命令为 `python tools/verify_releases.py`，all-stages-current.json/.txt记录十三个真实阶段全部通过。此检查只证明Git身份与已执行记录一致，不代替测试或人工阅读，也不重跑业务。主线源码、实验源码、构建及CI/clean运行器均未改，原clean仍证明其实际交付源码；修订仅修复发布记录读取工具。

修订以新era-12-r1保存。其完整SHA由实际创建后的Git解析另记在GIT-RELEASES.json，不在本记录中猜测自身SHA。业务阶段依然只有E00—E12，没有新增E13。早期schema的其他未知格式仍明确失败，不吞KeyError换取整体通过。
