package factoryos.governance;

import factoryos.domain.FactoryException;

/** 由可信入口确定的身份；HTTP的command JSON不能声明actor。 */
public record Actor(String id, Role role) {
    public Actor {
        if (id == null || !id.matches("[A-Za-z0-9][A-Za-z0-9._:-]{0,63}") || role == null) {
            throw new FactoryException(FactoryException.Code.INVALID_INPUT,
                    "actor requires a 1..64 character ASCII identity and role");
        }
    }

    public static Actor localTeaching() {
        return new Actor("local-teaching", Role.LOCAL_TEACHING);
    }
}
