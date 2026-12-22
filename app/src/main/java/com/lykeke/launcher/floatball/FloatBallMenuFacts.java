package com.lykeke.launcher.floatball;

/**
 *
 * <p><b>为什么单独一个类</b>：写成匿名内部类要占 {@code FloatBallService} 十行，
 * 而那个类贴着单文件门槛；与 {@link PetFacts} 同一处置——<b>服务那边只剩「new 一次」</b>。
 *
 * <p><b>为什么不让服务直接实现 {@code FloatBallMenuKey.Host}</b>：那样
 * {@code menuExpanded} 与 {@code collapseMenu} 就得开成包级可见，界面细节会从服务漏到
 * 兄弟类。转发一层，服务仍是窗口状态的唯一持有者。
 */
final class FloatBallMenuFacts implements FloatBallMenuKey.Host {

    private final FloatBallService service;

    FloatBallMenuFacts(FloatBallService service) {
        this.service = service;
    }

    @Override
    public void collapseMenu() {
        service.collapseMenu();
    }

    @Override
    public boolean isMenuExpanded() {
        return service.menuIsExpanded();
    }
}
