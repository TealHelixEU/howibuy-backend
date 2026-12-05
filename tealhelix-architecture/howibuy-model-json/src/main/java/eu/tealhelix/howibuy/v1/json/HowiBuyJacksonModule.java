package eu.tealhelix.howibuy.v1.json;

import eu.tealhelix.common.types.RepresentableAsString;
import eu.tealhelix.common.types.json.RepresentableAsStringKeySerializer;
import eu.tealhelix.common.types.json.RepresentableAsStringSerializer;
import tools.jackson.databind.module.SimpleModule;

public class HowiBuyJacksonModule extends SimpleModule {
	public HowiBuyJacksonModule() {
		// Let's keep them ordered alphabetically for sanity - but keep the ImmutableXxx.Builder mixins under the classes they build
		addSerializer(RepresentableAsString.class, new RepresentableAsStringSerializer());
		addKeySerializer(RepresentableAsString.class, new RepresentableAsStringKeySerializer());
	}
}
