#!/usr/bin/env python3
"""
CI 专用：把阿里云 Maven 镜像源注入 settings.gradle，
让 Gradle 在 Maven Central 限流时有可用的镜像回退。
只在 CI 环境执行，不改变本地开发构建行为。
"""
import sys

with open("settings.gradle", "r") as f:
    content = f.read()

aliyun_c = "        maven { url 'https://maven.aliyun.com/repository/central' }\n"
aliyun_g = "        maven { url 'https://maven.aliyun.com/repository/google' }\n"
aliyun_p = "        maven { url 'https://maven.aliyun.com/repository/gradle-plugin' }\n"

orig = content

# pluginManagement block
content = content.replace(
    "        google()\n        mavenCentral()\n        gradlePluginPortal()",
    "        google()\n" + aliyun_g + aliyun_c + aliyun_p
    + "        mavenCentral()\n        gradlePluginPortal()",
)

# dependencyResolutionManagement block
content = content.replace(
    "        google()\n        mavenCentral()\n    }\n}",
    "        google()\n" + aliyun_g + aliyun_c + "        mavenCentral()\n    }\n}",
)

if content == orig:
    print(
        "WARNING: settings.gradle pattern not found; skipping mirror injection",
        file=sys.stderr,
    )
else:
    with open("settings.gradle", "w") as f:
        f.write(content)
    print("OK: Aliyun mirrors injected into settings.gradle")
