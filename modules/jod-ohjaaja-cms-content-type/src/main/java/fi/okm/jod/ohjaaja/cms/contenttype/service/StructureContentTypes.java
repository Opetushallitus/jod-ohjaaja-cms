/*
 * Copyright (c) 2026 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.contenttype.service;

import com.liferay.dynamic.data.mapping.service.DDMStructureLocalService;
import fi.okm.jod.ohjaaja.cms.util.ContentType;

final class StructureContentTypes {

  private StructureContentTypes() {}

  static ContentType getContentType(
      DDMStructureLocalService ddmStructureLocalService, long structureId) {
    var structure = ddmStructureLocalService.fetchDDMStructure(structureId);
    return ContentType.fromStructureExternalReferenceCode(
        structure != null ? structure.getExternalReferenceCode() : null);
  }
}
