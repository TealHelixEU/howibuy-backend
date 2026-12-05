package eu.tealhelix.howibuy.sys;

import jakarta.inject.Singleton;

import eu.tealhelix.howibuy.v1.json.ObjectMapperModelUtils;
import io.quarkus.jackson.JsonMapperBuilderCustomizer;
import tools.jackson.databind.json.JsonMapper;

@Singleton
public class HowiBuyObjectMapperCustomizer implements JsonMapperBuilderCustomizer {
	@Override
	public void customize(JsonMapper.Builder builder) {
		ObjectMapperModelUtils.applyDefaultObjectMapperConfiguration(builder);
	}
}
