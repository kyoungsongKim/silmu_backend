package silmu.portal.permission;

import java.util.List;

public record MenuNode(Page page, List<MenuNode> children, boolean open) {}
