const SwaggerParser = require('@apidevtools/swagger-parser');
SwaggerParser.validate(process.argv[2] ?? 'docs/openapi/customer-service.openapi.json')
  .then(api => console.log(`PASS OpenAPI ${api.openapi}: ${api.info.title}`))
  .catch(error => { console.error(error.message); process.exitCode = 1; });
