# Roadmap

## Etapa 1 — Fundação
- [x] Projeto Android Kotlin + Jetpack Compose.
- [x] Contratos independentes dos motores de IA.
- [x] Diagnóstico inicial de hardware e armazenamento.
- [x] Recomendação conservadora de perfil por memória.
- [x] Regras iniciais para catálogo seguro de modelos.
- [ ] Validar compilação em ambiente Android/Gradle (a execução 48 confirmou a compilação Kotlin do app, mas falhou ao compilar o teste PNG que dependia de ImageIO; teste substituído e nova validação ainda pendente).

## Etapa 2 — Entrada e exportação de mídia
- [x] Seletor inicial de fotos e vídeos via Storage Access Framework.
- [x] Leitura inicial de dimensões, MIME e tamanho de imagem em I/O.
- [x] Leitura do EXIF para identificar rotação e espelhamento da foto.
- [x] Prévia limitada em memória com aplicação das oito orientações EXIF.
- [x] Adaptador Android de decodificação regional com BitmapRegionDecoder e transformação das oito orientações EXIF.
- [x] Mapeamento de regiões EXIF para coordenadas raw com teste de cobertura sem sobreposição para as oito orientações.
- [ ] Testes instrumentados da transformação visual EXIF em dispositivos Android; metadados completos de foto/vídeo.
- [x] Escritor de bitmap para URI de destino via Storage Access Framework (JPEG/PNG/WebP); integração com seletor de destino pendente.
- [x] Exportador PNG em streaming do arquivo RGBA para URI SAF, sem bitmap de saída completo em RAM.
- [ ] Fluxo de exportação completo na interface, sem sobrescrever o original.
- [ ] Testes instrumentados com arquivos grandes, rotação EXIF e pouco armazenamento.
- [x] Testes unitários do planejador de tiles.

## Etapa 3 — Photo AI
- [ ] Comparar modelos candidatos e licenças (Real-ESRGAN x4plus documentado como candidato; conversão ONNX, avaliação de qualidade e revisão de licenças ainda pendentes).
- [x] Integrar runtime ONNX Android com seleção CPU/XNNPACK/NNAPI, fallback para CPU e verificação SHA-256 antes de abrir o modelo.
- [x] Planejador de tiles com sobreposição, bordas e regiões de recorte.
- [x] Orquestração sequencial genérica de tiles, com progresso, cancelamento e escrita incremental por adaptadores.
- [x] Testes unitários do pipeline para sequência, dimensões, progresso, limpeza após falha e liberação de buffers.
- [x] Sink temporário RGBA8888 em disco, com escrita por linha dos tiles e sem bitmap de saída completo em RAM.
- [x] Encoder PNG RGBA em streaming com buffer limitado, validação de dimensões/tamanho e testes de leitura do PNG gerado.
- [x] Adaptador Android de recorte do núcleo dos tiles e coordenador regional de foto até o arquivo RGBA temporário.
- [x] Adaptador genérico de inferência ONNX para tiles Bitmap com tensor float32 NCHW, RGB/BGR e normalização configurável.
- [ ] Exportar, validar e publicar o primeiro modelo real de super-resolução; JPEG/WebP em streaming ainda pendentes.
- [x] Ponte de exportação PNG do resultado RGBA via Storage Access Framework; integração do fluxo de ponta a ponta na interface ainda pendente.
- [ ] Medir qualidade, velocidade, RAM e temperatura.

## Etapa 4 — Video AI
- [ ] Inspeção de contêiner, codecs, FPS e entrelaçamento.
- [ ] Pipeline de quadros com timestamps.
- [ ] Áudio separado e sincronismo validado.
- [ ] Processamento em segundo plano com recuperação.

## Etapa 5 — Model Hub e distribuição
- [ ] Catálogo remoto versionado.
- [ ] Download retomável e validação SHA-256.
- [ ] Atualização, remoção e rollback de modelos.

## Critério de conclusão
Nenhum recurso será marcado como pronto sem compilação, teste funcional e relatório de compatibilidade.
