# Possíveis duplicatas na importação

Na prévia de CSV, inclusive lotes OFX preparados para conferência, uma linha nova recebe o aviso de possível duplicata quando data civil, valor em centavos e tipo coincidem com um lançamento ativo do titular (manual ou importado), ou com outra linha nova do mesmo lote. A comparação usa os valores atuais do diário, inclusive após uma edição. Descrições diferentes podem representar o mesmo movimento. O aviso também pode aparecer para compras distintas de mesmo valor.

A resposta da prévia inclui somente o booleano `possibleDuplicate` sobre a possível coincidência. Ela não inclui IDs, descrições ou outros detalhes do lançamento correspondente. Lançamentos excluídos e os de outros titulares não entram na comparação. IDs repetidos e conflitos seguem as regras anteriores.

- Confira os avisos antes de confirmar a importação.
- Se quiser retirar uma linha suspeita, use **Retirar do CSV**. Só o texto em edição muda. Solicite uma nova prévia para voltar a importar.
- Se os avisos correspondem a movimentos que deseja manter, marque a confirmação explícita e confirme a importação.
- Durante uma operação pendente, retome somente o lote correspondente ou consulte o recibo. A recuperação preserva os dados já enviados.

A comparação é consultiva e acontece na prévia. Mudanças posteriores no diário e coincidências de outra data, valor ou tipo podem passar despercebidas. O servidor continua revalidando IDs na confirmação. O recurso permite registrar movimentos legítimos coincidentes, sem cancelar, alterar ou combinar automaticamente nenhum lançamento.

O teste do navegador usa exclusivamente movimentos fictícios do diário descartável. Os testes de integração conferem isolamento, exclusões, valores editados, conflitos e reimportação.
