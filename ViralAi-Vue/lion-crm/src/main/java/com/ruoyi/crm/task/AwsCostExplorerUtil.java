package com.ruoyi.crm.task;

import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.costexplorer.CostExplorerClient;
import software.amazon.awssdk.services.costexplorer.model.*;
import java.util.ArrayList;
import java.util.List;

public class AwsCostExplorerUtil {
    /**
     * 获取成本，按服务分组
     * @param start yyyy-MM-dd
     * @param end   yyyy-MM-dd（排他，例如要到12-02，end=12-03）
     * @return 成本结果
     */
    public static void queryCostByService(String start, String end) {
        // CE 固定 us-east-1
        AwsBasicCredentials creds = AwsBasicCredentials.create("", "");
        try (CostExplorerClient ceClient = CostExplorerClient.builder()
                .region(Region.US_EAST_1)
                .credentialsProvider(StaticCredentialsProvider.create(creds))
                .build()) {

            String nextToken = null;
            do {
                GetCostAndUsageRequest request = GetCostAndUsageRequest.builder()
                        .timePeriod(DateInterval.builder()
                                .start(start)
                                .end(end)
                                .build())
                        .granularity(Granularity.DAILY) // MONTHLY / DAILY / HOURLY
                        .metrics(List.of("UnblendedCost", "BlendedCost"))
                        // 分组维度：SERVICE / LINKED_ACCOUNT / REGION / TAG
                        .groupBy(GroupDefinition.builder()
                                .type(GroupDefinitionType.TAG)
                                .key("map-migrated")
                                .build())
                        .nextPageToken(nextToken)
                        .build();

                GetCostAndUsageResponse response = ceClient.getCostAndUsage(request);

                for (ResultByTime resultByTime : response.resultsByTime()) {
                    System.out.println("==== 时间段：" + resultByTime.timePeriod().start() + " ~ " + resultByTime.timePeriod().end());
                    for (Group group : resultByTime.groups()) {
                        String serviceName = group.keys().get(0);
                        MetricValue unblendedCost = group.metrics().get("UnblendedCost");
                        System.out.printf("服务：%-30s 金额：%s %s%n",
                                serviceName, unblendedCost.amount(), unblendedCost.unit());
                    }
                }
                nextToken = response.nextPageToken();
            } while (nextToken != null);

        }
    }

    public static void main(String[] args) {
        // 查询 2026-11-01 ~ 2026-12-01（11月整月）
        queryCostByService("2026-12-02", "2026-12-03");
    }
}

