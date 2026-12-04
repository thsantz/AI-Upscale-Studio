# Arquitetura técnica

## Princípios
1. Separar interface, orquestração de tarefas, inferência e codecs.
2. Não acoplar a interface a um modelo específico.
3. Tratar aceleração de hardware como capacidade opcional, nunca como requisito.
4. Limitar memória com tiles, filas controladas e liberação explícita de buffers.
5. Manter modelos e metadados versionados fora do APK.

## Camadas propostas

- **app**: navegação, seleção de mídia, configurações e apresentação de resultados.
- **core:domain**: contratos de tarefas, capacidades do dispositivo e configurações de qualidade.
- **core:inference**: abstração de backends e sessões de inferência.
- **core:media**: leitura, escrita, conversão de cor e integração com codecs.
- **core:jobs**: execução em segundo plano, progresso, persistência e recuperação.
- **feature:photo**: fluxos de restauração e upscale de imagens.
- **feature:video**: pipeline de vídeo, processamento por quadros e áudio.
- **feature:modelhub**: catálogo, download, validação, atualização e remoção de modelos.

Os módulos serão extraídos gradualmente quando as interfaces e dependências estiverem estáveis.

## Seleção de backend
O primeiro runtime implementado é ONNX Runtime Android. O modo automático solicita XNNPACK; o modo CPU usa o provider padrão; o modo GPU preferido solicita NNAPI a partir do Android 8.1/API 27. A sessão mantém CPU como fallback. XNNPACK é otimização de CPU, não GPU. NNAPI é uma interface para aceleradores e pode particionar o grafo entre dispositivos; não se presume que toda a inferência rode na GPU/NPU. Avaliar ONNX Runtime, NCNN e Vulkan por modelo e dispositivo. A escolha deve considerar qualidade numérica, latência, consumo de RAM, estabilidade térmica, tamanho do modelo e compatibilidade dos operadores.

## Pipeline de imagem
1. Decodificar a imagem e preservar orientação/metadados relevantes.
2. Analisar dimensões, formato, memória disponível e capacidade do dispositivo.
3. Preparar tiles com sobreposição para reduzir artefatos nas bordas.
4. Executar inferência e recompor os tiles.
5. Aplicar pós-processamento controlado e exportar.
6. Validar dimensões, integridade e perfil de cor do arquivo final.

## Pipeline de vídeo
1. Inspecionar contêiner, codecs, resolução, taxa de quadros, áudio e entrelaçamento.
2. Decodificar com MediaCodec/FFmpeg conforme suporte e licenciamento.
3. Processar quadros em lotes limitados, mantendo timestamps.
4. Reencodar vídeo e preservar ou remultiplexar áudio separadamente.
5. Verificar sincronismo, duração, taxa de quadros e integridade do arquivo.

## Critérios para aprovar modelos
Nenhum modelo será promovido apenas por ser popular. Cada candidato deve passar por:
- licença e redistribuição verificadas;
- compatibilidade de runtime e operadores;
- qualidade visual em conjunto de testes representativo;
- comparação de artefatos, texturas e rostos;
- tempo por megapixel/quadro;
- pico de RAM e tamanho de download;
- estabilidade em CPU e aceleradores disponíveis.

## Distribuição de modelos
O AI Model Hub deve usar manifesto versionado com identificador, versão, tamanho, hash criptográfico, licença, arquitetura suportada e requisitos mínimos. Downloads devem ser retomáveis e validados antes de ativação. Atualizações precisam permitir rollback para a última versão funcional.

## Segurança e privacidade
Processamento local por padrão. Não enviar fotos ou vídeos para servidores sem consentimento explícito. Validar arquivos baixados por hash antes de carregá-los.
