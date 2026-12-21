/*
 * Copyright (c) 2026 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.news.model.listener;

import com.liferay.dynamic.data.mapping.model.DDMStructure;
import com.liferay.portal.kernel.model.ModelListener;
import fi.okm.jod.ohjaaja.cms.util.StructureInitializer;
import org.osgi.service.component.annotations.Component;

@Component(service = ModelListener.class)
public class DDMStructureNewsCacheModelListener extends BaseNewsCacheModelListener<DDMStructure> {

  // The news and their ingress field are found by the news structure
  @Override
  protected boolean affectsNews(DDMStructure structure) {
    return StructureInitializer.NEWS_STRUCTURE_EXTERNAL_REFERENCE_CODE.equals(
        structure.getExternalReferenceCode());
  }
}
