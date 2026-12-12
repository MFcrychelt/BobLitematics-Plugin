package me.minecavern.projects.model;

import java.util.UUID;

/**
 * Запись персонального реестра кастомного блока: кто, что и когда поставил.
 * Реестр используется при завершении проекта, чтобы учитывать только реально
 * поставленные игроками блоки, а не уже существующие в зоне.
 */
public record CustomBlockPlacement(String itemKey, UUID playerUuid, String playerName, long placedAt) {
}
