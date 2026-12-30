package factoryos.application;

import factoryos.application.port.CommandExecutor;

/** 工作台额外需要整厂读取能力。命令入口继续只依赖 CommandExecutor。 */
public interface WorkshopService extends CommandExecutor {
    WorkshopSnapshot snapshot();
}
